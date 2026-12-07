package dev.cubentia.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import dev.cubentia.app.camera.CameraModule
import dev.cubentia.app.camera.CameraScanLauncher
import dev.cubentia.app.camera.ContinuousFrame
import dev.cubentia.app.camera.ContinuousFrameTap
import dev.cubentia.app.camera.ContinuousOverlayQuad
import dev.cubentia.app.camera.ContinuousScanEngine
import dev.cubentia.app.camera.ContinuousScanEngineFactory
import dev.cubentia.app.camera.GuidedScanActivity
import dev.cubentia.app.camera.GuidedScanPhase
import dev.cubentia.app.camera.GuidedScanViewModel
import dev.cubentia.app.camera.ScanFrame
import dev.cubentia.app.camera.ScanFrameSource
import dev.cubentia.app.camera.ScanNetFaceCaptured
import dev.cubentia.app.camera.ShutterSound
import dev.cubentia.app.camera.YuvFrame
import dev.cubentia.app.camera.continuous.ContinuousScanEngineModule
import dev.cubentia.app.camera.continuous.CountingStickerCenterSession
import dev.cubentia.app.camera.continuous.LiteRtStickerCenterDetector
import dev.cubentia.app.camera.continuous.makeBlankYuv
import dev.cubentia.app.camera.session.QuickScanSessionController
import dev.cubentia.app.camera.session.SessionPhase
import dev.cubentia.app.camera.testFreeFrame
import dev.cubentia.app.camera.testHandoff
import dev.cubentia.app.camera.testSnapshot
import dev.cubentia.app.di.FlagsModule
import dev.cubentia.app.scan.RunScanColorsExtra
import dev.cubentia.app.scan.ScanFlowContract
import dev.cubentia.app.scan.ScanLauncher
import dev.cubentia.app.scan.ScanOutcome
import dev.cubentia.app.ui.editor.FACE_FADE_MS
import dev.cubentia.app.ui.editor.FACE_HOLD_MS
import dev.cubentia.app.ui.solve.SolveFlowViewModel
import dev.cubentia.app.ui.solve.SolvePhase
import dev.cubentia.application.port.CalibrationLoad
import dev.cubentia.application.port.CalibrationRepository
import dev.cubentia.application.port.FeatureFlag
import dev.cubentia.application.port.FeatureFlags
import dev.cubentia.application.port.FlagLevel
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.cube.NotationResult
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.CellReading
import dev.cubentia.domain.recognition.FrameStats
import dev.cubentia.domain.recognition.Lab
import dev.cubentia.domain.recognition.QuickScanPlan
import dev.cubentia.domain.recognition.continuous.ContinuousScanCue
import dev.cubentia.domain.recognition.continuous.ContinuousScanExport
import dev.cubentia.domain.recognition.continuous.FaceSlot
import dev.cubentia.domain.recognition.continuous.Point2D
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Duration
import java.util.Optional
import java.util.concurrent.ExecutorService
import javax.inject.Inject

@HiltAndroidTest
@UninstallModules(CameraModule::class, ContinuousScanEngineModule::class, FlagsModule::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
class ContinuousQuickScanRouteTest {
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private val camera = FakeFrames()

    @BindValue internal val frames: ScanFrameSource = camera

    @Inject lateinit var repository: CalibrationRepository

    @BindValue val launcher: ScanLauncher =
        object : ScanLauncher by CameraScanLauncher() {
            override fun hasCamera(context: Context) = true
        }

    @Before
    fun setup() {
        hilt.inject()
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA)
    }

    private var quickLevel = FlagLevel.BETA

    @BindValue val flags: FeatureFlags =
        object : FeatureFlags {
            override fun level(flag: FeatureFlag) = if (flag == FeatureFlag.QUICK_SCAN) quickLevel else FlagLevel.GA
        }

    private var exported: ContinuousScanExport = ContinuousScanExport.Partial(testHandoff(emptyList()))

    /** How many engines the factory made (one per scan, kept across a rotation) and how often one was reset. */
    private var enginesCreated = 0

    @Volatile private var exports = 0

    @Volatile private var unavailable = false

    @Volatile private var engineResets = 0

    /** GH #404: the engines closed, in order. */
    private val closedEngines = java.util.concurrent.CopyOnWriteArrayList<ContinuousScanEngine>()

    /**
     * When set, the engine's export waits on the analyzer thread until it opens: an export the analyzer finishes before
     * main suspends on it completes inside the tap, so a test that needs one in flight holds it here.
     */
    @Volatile private var exportGate: java.util.concurrent.CountDownLatch? = null

    /** Story 10.40: whether the fake engines say they run the free-order reader. */
    @Volatile private var freeOrderReader = false

    /** When set, the factory makes these engines instead of the fake: the module's real ones. */
    private var realEngines: ContinuousScanEngineFactory? = null

    @BindValue internal val engines: ContinuousScanEngineFactory =
        ContinuousScanEngineFactory {
            enginesCreated++
            realEngines?.create() ?: object : ContinuousScanEngine {
                override val detectorUnavailable get() = unavailable

                override val freeOrder get() = freeOrderReader

                override fun processFrame(
                    frame: YuvFrame,
                    rotationDegrees: Int,
                    viewWidth: Int,
                    viewHeight: Int,
                    savedCalibration: CalibrationCenters?,
                    torchLit: Boolean,
                    sensorTimestampNs: Long,
                ) = error("camera supplies processed frames")

                /** Story 10.34: the recording (or baseline timing) tap, as the real engine keeps it until the next reset. */
                private var tap: ContinuousFrameTap? = null

                override fun reset() {
                    assertTrue(Thread.currentThread() !== Looper.getMainLooper().thread)
                    engineResets++
                    tap = null
                    exported = ContinuousScanExport.Partial(testHandoff(emptyList()))
                }

                override fun record(tap: ContinuousFrameTap?) {
                    reset()
                    this.tap = tap
                }

                override fun frameDone(
                    sensorTimestampNs: Long,
                    analyzerNs: Long,
                    rotation: Int,
                    imageWidth: Int,
                    imageHeight: Int,
                    cropLeft: Int,
                    cropTop: Int,
                    cropRight: Int,
                    cropBottom: Int,
                ) {
                    tap?.frameDone(
                        sensorTimestampNs,
                        analyzerNs,
                        rotation,
                        imageWidth,
                        imageHeight,
                        cropLeft,
                        cropTop,
                        cropRight,
                        cropBottom,
                    )
                }

                override fun close() {
                    assertTrue(Thread.currentThread() !== Looper.getMainLooper().thread)
                    closedEngines += this
                }

                /** GH #406: a fixed per-stage timing body, as the debug pipeline engine reports at finish. */
                override fun timingRunLine(): String = TIMING_BODY

                override fun export(): ContinuousScanExport {
                    assertTrue(Thread.currentThread() !== Looper.getMainLooper().thread)
                    exports++
                    exportGate?.await()
                    return exported
                }
            }
        }

    private fun show(
        faces: List<Face>,
        cue: ContinuousScanCue = ContinuousScanCue.TiltAdjacent,
        anchored: Boolean = true,
        blank: FaceSlot? = null,
        canComplete: Boolean = true,
        blanks: Set<FaceSlot> = setOfNotNull(blank),
        conflicts: List<FaceSlot> = emptyList(),
        centresOnly: Boolean = false,
        ownCentres: Boolean = true,
    ) {
        val handoff =
            testHandoff(faces, anchored, blanks = blanks, centresOnly = centresOnly)
                .let { if (ownCentres) it else it.copy(calibration = null) }
        exported =
            if (cue == ContinuousScanCue.AllVerified && canComplete) {
                ContinuousScanExport.Complete(CubeState.SOLVED, CubeState.SOLVED.toFacelets(), handoff)
            } else {
                ContinuousScanExport.Partial(handoff)
            }
        camera.feed(ScanFrame(stats(Color.WHITE), 0, continuous = ContinuousFrame(testSnapshot(handoff, cue, conflicts), emptyList())))
    }

    /**
     * Story 10.40: a frame of the free-order reader with [sides] sides seen; an [accepted] cube is also what the engine
     * then exports, as the real one does: complete, with no measured centres.
     */
    private fun showFree(
        sides: Int,
        accepted: CubeState? = null,
    ) {
        if (accepted != null) {
            val colors = accepted.toFacelets().colors
            val whole = testHandoff(Face.entries)
            val faces =
                whole.faces.mapValues { (face, read) ->
                    read.copy(colors = colors.subList(face.ordinal * 9, face.ordinal * 9 + 9).toList(), labs = List(9) { null })
                }
            exported = ContinuousScanExport.Complete(accepted, accepted.toFacelets(), whole.copy(faces = faces, calibration = null))
        }
        camera.feed(ScanFrame(stats(Color.WHITE), 0, continuous = testFreeFrame(sides, accepted = accepted)))
    }

    /** Story 10.40: the free-order scan from the Solve tab: tiles and "Sides seen", then the accepted cube's review. */
    @Test fun aFreeOrderScanShowsSidesSeenAndAnAcceptedCubeOpensTheReviewWhoseAcceptReturnsToSolve() {
        freeOrderReader = true
        // A saved calibration is not loaded for the live scan: the free-order reader names colours from the scan itself.
        runBlocking { repository.save(CalibrationCenters(ScanRouteTest.labs)) }
        quickScanActivity { scan, model ->
            settle(model)
            rule.onNodeWithTag("quickScan:tiles").assertExists()
            rule.onNodeWithTag("quickScan:net").assertDoesNotExist()
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 0/6")
            rule.onNodeWithTag("quickScan:cue").assertTextEquals("Bring the cube into view.")
            assertEquals(null, model.liveSaved)
            assertEquals(null, camera.savedCalibration())
            showFree(3)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 3/6")
            rule.onNodeWithTag("quickScan:cue").assertTextEquals("Turn the cube to show every side (3 of 6 seen).")
            rule.onNodeWithTag("quickScan:reviewAndCorrect").assertDoesNotExist()
            assertTrue(!model.analysisHeld)
            showFree(6, accepted = CubeState.SOLVED)
            rule.onNodeWithTag("quickScan:cue").assertTextEquals("All 54 stickers verified.")
            // The analysis stops at the accepted cube: no further frame reaches the reader.
            assertTrue(model.analysisHeld)
            assertTrue(!camera.analyzing())
            advanceHold(model)
            rule.onNodeWithTag("review:retakeFaces").assertExists()
            // Retakes from this review read the saved torch-less calibration: the scan measured no centres.
            assertEquals(CalibrationCenters(ScanRouteTest.labs), (model.phase as GuidedScanPhase.Review).calibration)
            rule.onNodeWithTag("review:accept").performScrollTo().performClick()
            // A solved cube: the Solve tab shows its already-solved message (checked by quickScanActivity).
            assertEquals(ScanOutcome.Accepted(CubeState.SOLVED), outcome(scan.get()))
        }
    }

    /** Story 10.40: with no saved calibration an accepted cube still opens Scan Review with its 54 colours, and Accept returns it. */
    @Test fun withNoSavedCalibrationAnAcceptedFreeOrderCubeOpensTheReviewWithIts54ColoursAndAcceptReturnsIt() {
        freeOrderReader = true
        val cube = CubeState.SOLVED.apply((Notation.parse("R U F' L2 D B' R2 U'") as NotationResult.Parsed).moves)
        quickScanActivity { scan, model ->
            settle(model)
            showFree(6, accepted = cube)
            rule.onNodeWithTag("quickScan:cue").assertTextEquals("All 54 stickers verified.")
            advanceHold(model)
            rule.onNodeWithTag("review:accept").assertExists()
            val review = model.phase as GuidedScanPhase.Review
            assertEquals(null, review.calibration)
            assertEquals(54, review.review.stickers.size)
            assertEquals(cube.toFacelets().colors, review.review.stickers)
            rule.onNodeWithTag("review:accept").performScrollTo().performClick()
            assertEquals(ScanOutcome.Accepted(cube), outcome(scan.get()))
        }
    }

    /** Story 10.40: the same with a solved cube: the Solve tab ends on its already-solved message. */
    @Test fun withNoSavedCalibrationAnAcceptedSolvedFreeOrderCubeEndsOnTheAlreadySolvedMessage() {
        freeOrderReader = true
        quickScanActivity { scan, model ->
            settle(model)
            showFree(6, accepted = CubeState.SOLVED)
            advanceHold(model)
            assertEquals(CubeState.SOLVED.toFacelets().colors, (model.phase as GuidedScanPhase.Review).review.stickers)
            rule.onNodeWithTag("review:accept").performScrollTo().performClick()
            // quickScanActivity delivers the result and checks the Solve tab's already-solved message.
            assertEquals(ScanOutcome.Accepted(CubeState.SOLVED), outcome(scan.get()))
        }
    }

    @Test fun resetClearsAFreeOrderScanAndItsThirtySecondClock() {
        freeOrderReader = true
        quickScanActivity { _, model ->
            showFree(6)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 6/6")
            rule.onNodeWithTag("quickScan:cue").assertTextEquals("Tilt the cube so two sides show at once.")
            assertTrue(model.continuous.sixSeenAtMs != null)
            val resets = engineResets
            rule.onNodeWithTag("quickScan:reset").performClick()
            settle(model)
            assertEquals(resets + 1, engineResets)
            rule.onNodeWithTag("quickScan:tiles").assertExists()
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 0/6")
            rule.onNodeWithTag("quickScan:cue").assertTextEquals("Bring the cube into view.")
            assertEquals(null, model.continuous.sixSeenAtMs)
            assertEquals(null, model.continuous.free)
            assertTrue(model.continuous.freeOrder)
            // An accepted scan can be reset too, during its hold: no review opens.
            showFree(6, accepted = CubeState.SOLVED)
            rule.onNodeWithTag("quickScan:reset").performClick()
            advanceHold(model)
            rule.onNodeWithTag("review:accept").assertDoesNotExist()
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 0/6")
            assertTrue(!model.analysisHeld)
        }
    }

    @Test fun fromAFreeOrderScanGuidedAsksForAllSixFacesAndTheEditorOpensEmpty() {
        freeOrderReader = true
        quickScanActivity { scan, model ->
            showFree(5)
            // Whatever the engine would export, nothing of a free-order scan is kept.
            exported = ContinuousScanExport.Partial(testHandoff(Face.entries))
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 1 of 6")
            assertTrue(checkNotNull(model.handoff).faces.isEmpty())
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            waitForCamera(continuous = true)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 5/6")
            rule.onNodeWithTag("scanEnterColors").performClick()
            settle(model)
            assertEquals(ScanOutcome.FellBackToEditor(null), outcome(scan.get()))
        }
    }

    @Test fun closeLeavesAFreeOrderScanAtOnceWithNoSideSeen() {
        freeOrderReader = true
        quickScanActivity { scan, model ->
            showFree(0)
            settle(model)
            rule.onNodeWithTag("scanClose").performClick()
            rule.waitForIdle()
            rule.onNodeWithTag("scan:discard").assertDoesNotExist()
            assertTrue(scan.get().isFinishing)
            assertEquals(ScanOutcome.Cancelled, outcome(scan.get()))
        }
    }

    @Test fun closeAndBackAskFirstOnceAFreeOrderScanHasSeenASide() {
        freeOrderReader = true
        quickScanActivity { scan, model ->
            showFree(1)
            rule.onNodeWithTag("scanClose").performClick()
            assertQuickScanDiscardCopy()
            rule.onNodeWithTag("scan:discard:cancel").performClick()
            settle(model)
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            assertQuickScanDiscardCopy()
            assertTrue(!scan.get().isFinishing)
        }
    }

    @Test fun theUnavailableCardReplacesAFreeOrderScanAsItDoesTheMappers() {
        freeOrderReader = true
        quickScanActivity { _, model ->
            showFree(2)
            feedUnavailable()
            settle(model)
            assertUnavailableCard(model)
        }
    }

    @Test fun completionOpensReviewAndAcceptReturnsToSolve() {
        quickScanActivity { scan, model ->
            show(Face.entries, ContinuousScanCue.AllVerified)
            advanceHold(model)
            rule.onNodeWithTag("review:retakeFaces").assertExists()
            rule.onNodeWithTag("review:accept").performScrollTo().performClick()
            assertEquals(ScanOutcome.Accepted(CubeState.SOLVED), outcome(scan.get()))
        }
    }

    @Test fun finishingLogsTheTimingRunLineOnceImmediatelyBeforeTheRunLine() {
        quickScanActivity { scan, model ->
            show(Face.entries, ContinuousScanCue.AllVerified)
            advanceHold(model)
            rule.onNodeWithTag("review:accept").performScrollTo().performClick()
            assertEquals(ScanOutcome.Accepted(CubeState.SOLVED), outcome(scan.get()))
            // GH #406: the engine's timing run line is logged once, directly before the run line it belongs to.
            val logged = ShadowLog.getLogsForTag(ScanDiagnostics.TAG).map { it.msg }
            val timing = logged.filter { it.startsWith("quickScan timing run ") }
            assertEquals(logged.toString(), 1, timing.size)
            assertTrue(
                timing.single(),
                Regex("quickScan timing run ${Regex.escape(TIMING_BODY)} device=[A-Za-z0-9-]+").matches(timing.single()),
            )
            val at = logged.indexOf(timing.single())
            assertTrue(logged.toString(), logged.getOrNull(at + 1)?.startsWith("quickScan run ") == true)
            assertEquals(1, quickScanRuns().size)
        }
    }

    @Test fun resetDuringHoldCancelsReviewAndPreservesTorch() {
        camera.flash = true
        quickScanActivity { _, model ->
            show(listOf(Face.U))
            rule.onNodeWithTag("quickScan:torch").assert(hasText("Torch off")).performClick()
            show(Face.entries, ContinuousScanCue.AllVerified)
            rule.onNodeWithTag("quickScan:cue").assertTextEquals("All 54 stickers verified.")
            rule.onNodeWithTag("quickScan:reset").performClick()
            advanceHold(model)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 0/6")
            rule.onNodeWithTag("quickScan:torch").assert(hasText("Torch on"))
            assertTrue(!model.analysisHeld)
        }
    }

    /** GH #477: a reset map is a new scan, so the activity releases the metering on the cube. */
    @Test fun resetReleasesTheCubeMetering() {
        quickScanActivity { _, model ->
            show(listOf(Face.U))
            val before = camera.meteringReleases
            rule.onNodeWithTag("quickScan:reset").performClick()
            settle(model)
            assertEquals(before + 1, camera.meteringReleases)
        }
    }

    @Test fun partialExportAfterCompleteResumesFrames() {
        quickScanActivity { _, model ->
            show(Face.entries, ContinuousScanCue.AllVerified, canComplete = false)
            advanceHold(model)
            assertTrue(!model.analysisHeld)
            show(listOf(Face.U, Face.R))
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 2/6")
        }
    }

    @Test fun unanchoredEditorIsBlankAndUnanchoredGuidedAsksAllSix() {
        quickScanActivity { scan, model ->
            show(listOf(Face.U), anchored = false)
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 1 of 6")
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            waitForCamera(continuous = true)
            rule.onNodeWithTag("scanEnterColors").performClick()
            settle(model)
            assertEquals(ScanOutcome.FellBackToEditor(null), outcome(scan.get()))
        }
    }

    @Test fun twistOffersSeededEditorAndResetUnlocksScanning() {
        quickScanActivity { scan, model ->
            val faces = listOf(Face.U, Face.F, Face.R)
            show(faces, ContinuousScanCue.LayerTwistDetected)
            assertTrue(model.analysisHeld)
            rule.onNodeWithTag("quickScan:reset").performClick()
            settle(model)
            assertTrue(!model.analysisHeld)
            show(faces, ContinuousScanCue.LayerTwistDetected)
            rule.onNodeWithTag("scanEnterColors").performClick()
            settle(model)
            assertEquals(ScanOutcome.FellBackToEditor(testHandoff(faces).toFallbackStickers()), outcome(scan.get()))
        }
    }

    @Test fun guidedConflictAsksOnlyForUnreadFaceAndBackRestoresMapWithTorchOff() {
        camera.flash = true
        quickScanActivity { scan, model ->
            show(Face.entries, ContinuousScanCue.ResolveConflict(Face.F), blank = FaceSlot(Face.F, 2))
            rule.onNodeWithTag("quickScan:torch").performClick()
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 1 of 1")
            rule.onNodeWithText("Show the green center.").assertIsDisplayed()
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 6/6")
            rule.onNodeWithTag("quickScan:torch").assert(hasText("Torch off"))
            scan.get().onBackPressedDispatcher.onBackPressed()
            assertQuickScanDiscardCopy()
            rule.onNodeWithTag("scan:discard:cancel").performClick()
            rule.onNodeWithTag("scanClose").performClick()
            rule.onNodeWithTag("scan:discard:confirm").performClick()
            assertEquals(ScanOutcome.Cancelled, outcome(scan.get()))
        }
    }

    @Test fun backgroundAndRotationKeepMappedFacesAndTurnTorchOff() {
        camera.flash = true
        quickScanActivity { scan, model ->
            show(listOf(Face.U, Face.R))
            rule.onNodeWithTag("quickScan:torch").performClick()
            scan
                .pause()
                .stop()
                .restart()
                .start()
                .resume()
            settle(model)
            rule.onNodeWithTag("quickScan:torch").assert(hasText("Torch off"))
            scan.recreate()
            waitForCamera(continuous = true)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 2/6")
        }
    }

    /**
     * GH #415: a resize across the portrait boundary without recreating the Activity swaps the layout, which makes a new
     * preview view; the camera is started again for it rather than staying bound to the old one.
     */
    @Test fun aResizeAcrossThePortraitBoundaryRestartsTheCameraOnTheNewPreview() {
        quickScanActivity { scan, model ->
            show(listOf(Face.U, Face.R))
            assertEquals(1, camera.previews)
            val startsBefore = camera.starts
            RuntimeEnvironment.setQualifiers("w891dp-h411dp-land")
            // An in-place resize: the configuration reaches the running Activity, which is not recreated.
            scan.get().onConfigurationChanged(RuntimeEnvironment.getApplication().resources.configuration)
            settle(model)
            waitForCamera(continuous = true)
            assertEquals(2, camera.previews)
            assertTrue("starts ${camera.starts}", camera.starts > startsBefore)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 2/6")
        }
    }

    @Test fun offHidesSolveButtonAndDirectIntentIsUnavailable() {
        quickLevel = FlagLevel.OFF
        val main = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            rule.awaitSynced { rule.onAllNodesWithTag("welcome:imNew").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("welcome:imNew").performClick()
            rule.onNodeWithTag("nav:solve").performClick()
            rule.onNodeWithTag("solve:quickScan").assertDoesNotExist()
            val intent = launcher.quickScanIntent(main.get())
            val scan = setupScan(intent)
            try {
                rule.onNodeWithTag("scanUnavailable").assertIsDisplayed()
                rule.onNodeWithTag("quickScan:continuous").assertDoesNotExist()
            } finally {
                scan.pause().stop().destroy()
            }
        } finally {
            main.pause().stop().destroy()
        }
    }

    /**
     * GH #390: the detector latches unavailable and the camera delivers the frame it failed on; the snapshot it carries is
     * an empty one, so a test sees at once if the card's route ever published it over the shown map.
     */
    private fun feedUnavailable(beforeMainHandlesFrame: () -> Unit = {}) {
        unavailable = true
        val frame = ContinuousFrame(testSnapshot(testHandoff(emptyList())), emptyList())
        camera.feed(ScanFrame(stats(Color.WHITE), 0, continuous = frame), beforeMainHandlesFrame)
    }

    private val unavailableMessage = "Quick Scan isn't available right now. You can scan face by face or enter your cube's colors by hand."

    private fun waitForUnavailableCard() {
        rule.awaitSynced {
            rule.onAllNodesWithTag("quickScanUnavailable").fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** The card alone: its exact text, its two actions in order, *Close* above, and nothing of the live scan. */
    private fun assertUnavailableCard(model: GuidedScanViewModel) {
        assertEquals(GuidedScanPhase.QuickScanUnavailable, model.phase)
        rule.onNodeWithTag("quickScanUnavailable").assertIsDisplayed()
        rule.onNodeWithText(unavailableMessage).assertIsDisplayed()
        val actions = rule.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag("quickScanUnavailable")))
        actions.assertCountEquals(2)
        actions[0].assertTextEquals("Scan face by face")
        actions[1].assertTextEquals("Enter colors instead")
        rule.onNodeWithTag("scanClose").assertIsDisplayed()
        for (tag in listOf("continuous", "count", "cue", "net", "announcement", "reset", "faceByFace", "torch", "reviewAndCorrect")) {
            rule.onNodeWithTag("quickScan:$tag").assertDoesNotExist()
        }
        rule.onNodeWithTag("scanViewfinder").assertDoesNotExist()
        rule.onNodeWithText("Bring the cube into view.").assertDoesNotExist()
        // No torch and no analysis while the card shows.
        assertEquals(false, model.torchOn)
        assertTrue(camera.receiver == null)
    }

    @Test fun unavailableBeforeMappingShowsTheCardAndCloseCancelsAtOnce() {
        quickScanActivity { scan, model ->
            rule.onNodeWithTag("quickScan:cue").assertTextEquals("Bring the cube into view.")
            feedUnavailable()
            settle(model)
            assertUnavailableCard(model)
            rule.onNodeWithTag("scanClose").performClick()
            rule.onNodeWithTag("scan:discard").assertDoesNotExist()
            assertTrue(scan.get().isFinishing)
            assertEquals(ScanOutcome.Cancelled, outcome(scan.get()))
        }
    }

    @Test fun unavailableBeforeMappingBackCancelsAtOnce() {
        quickScanActivity { scan, model ->
            feedUnavailable()
            settle(model)
            assertUnavailableCard(model)
            scan.get().onBackPressedDispatcher.onBackPressed()
            rule.onNodeWithTag("scan:discard").assertDoesNotExist()
            assertTrue(scan.get().isFinishing)
            assertEquals(ScanOutcome.Cancelled, outcome(scan.get()))
        }
    }

    @Test fun unavailableBeforeMappingEnterColorsOpensAnEmptyEditor() {
        quickScanActivity { scan, model ->
            feedUnavailable()
            settle(model)
            assertUnavailableCard(model)
            rule.onNodeWithTag("scanEnterColors").performClick()
            settle(model)
            assertEquals(1, exports)
            assertEquals(ScanOutcome.FellBackToEditor(null), outcome(scan.get()))
        }
    }

    @Test fun unavailableWithMappedSidesTurnsOffTorchAndConfirmsCloseAndBack() {
        camera.flash = true
        quickScanActivity { scan, model ->
            showThreeFullyReadFaces()
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 6/6")
            rule.onNodeWithTag("quickScan:torch").performClick()
            settle(model)
            assertEquals(true, model.torchOn)
            assertEquals(true, camera.torchCalls.last())
            val before = model.continuous
            feedUnavailable()
            settle(model)
            assertUnavailableCard(model)
            // The map the card's actions work from is the one the live scan showed, and the camera is told torch off.
            assertEquals(before, model.continuous)
            assertEquals(false, camera.torchCalls.last())
            assertEquals(0, engineResets)
            rule.onNodeWithTag("scanClose").performClick()
            assertQuickScanDiscardCopy()
            assertTrue(!scan.get().isFinishing)
            rule.onNodeWithTag("scan:discard:cancel").performClick()
            rule.waitForIdle()
            rule.onNodeWithTag("scan:discard").assertDoesNotExist()
            assertUnavailableCard(model)
            scan.get().onBackPressedDispatcher.onBackPressed()
            assertQuickScanDiscardCopy()
            rule.onNodeWithTag("scan:discard:confirm").performClick()
            assertTrue(scan.get().isFinishing)
            assertEquals(ScanOutcome.Cancelled, outcome(scan.get()))
        }
    }

    @Test fun scanFaceByFaceOnTheCardAsksForTheSameFacesAsTheLiveButtonAndBackReturnsToTheCardWithTheMapIntact() {
        quickScanActivity { scan, model ->
            showThreeFullyReadFaces()
            val before = model.continuous
            val stickers = exported.handoff.toFallbackStickers()
            // What the live screen's button asks for, to compare the card's with.
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            val liveHandOver = model.phase
            val liveKept = model.handoff
            assertTrue((liveHandOver as GuidedScanPhase.Viewfinder).handOver)
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            waitForCamera(continuous = true)
            assertEquals(before, model.continuous)

            feedUnavailable()
            settle(model)
            assertUnavailableCard(model)
            val exportsBefore = exports
            repeat(2) { round ->
                rule.onNodeWithText("Scan face by face").performClick()
                settle(model)
                // A fresh export each time, and the same hand-over as the live button's: only B, L and D are asked for.
                assertEquals(exportsBefore + round + 1, exports)
                rule.onNodeWithTag("scanProgress").assertTextEquals("Face 1 of 3")
                rule.onNodeWithText("Show the blue center.").assertIsDisplayed()
                assertEquals(liveHandOver, model.phase)
                assertEquals(liveKept, model.handoff)
                assertEquals(setOf(Face.U, Face.F, Face.R), model.handoff?.faces?.keys)
                // Back returns to the card, never to the live scan, with the map intact.
                scan.get().onBackPressedDispatcher.onBackPressed()
                settle(model)
                assertUnavailableCard(model)
                assertEquals(before, model.continuous)
                assertEquals(null, model.handoff)
            }
            assertEquals(0, engineResets)
            rule.onNodeWithTag("scanEnterColors").performClick()
            settle(model)
            assertEquals(exportsBefore + 3, exports)
            assertEquals(ScanOutcome.FellBackToEditor(stickers), outcome(scan.get()))
        }
    }

    @Test fun reopeningWithTheDetectorUnavailableShowsTheCardAtOnceAndNeverStartsTheLiveScan() {
        // The detector latched in an earlier scan of this app process: the new engine reports it before any frame.
        unavailable = true
        quickScanActivity(ready = ::waitForUnavailableCard) { scan, model ->
            settle(model)
            assertUnavailableCard(model)
            // No frame was fed: the live scan was never composed (it alone makes the preview) and no analysis started.
            assertEquals(0, camera.previews)
            assertEquals(0, camera.starts)
            assertTrue(!camera.continuous)
            assertEquals(1, enginesCreated)
            rule.onNodeWithTag("scanEnterColors").performClick()
            settle(model)
            assertEquals(1, exports)
            assertEquals(ScanOutcome.FellBackToEditor(null), outcome(scan.get()))
        }
    }

    @Suppress("DEPRECATION") // The system's permission result, delivered as the platform does.
    @Test
    fun aCameraGrantWhileTheDetectorIsUnavailableOpensTheCard() {
        unavailable = true
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        val scan = setupScan(launcher.quickScanIntent(app))
        try {
            val model = ViewModelProvider(scan.get())[GuidedScanViewModel::class.java]
            rule.awaitSynced {
                model.calibrationLoaded && rule.onAllNodesWithTag("scanRationale").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Continue").performClick()
            val request = shadowOf(scan.get()).lastRequestedPermission
            assertEquals(listOf(Manifest.permission.CAMERA), request.requestedPermissions.toList())
            shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
            scan.get().onRequestPermissionsResult(
                request.requestCode,
                request.requestedPermissions,
                intArrayOf(PackageManager.PERMISSION_GRANTED),
            )
            settle(model)
            assertUnavailableCard(model)
            assertEquals(0, camera.previews)
            assertEquals(0, camera.starts)
        } finally {
            scan.pause().stop().destroy()
        }
    }

    @Test fun theCameraReadsTheRepositoryCalibrationAfterLoadAndTheNewOneAfterAMidScreenSave() {
        // Story 10.37 E9: the supplier the activity registers returns only the persisted calibration, read live.
        val stored = CalibrationCenters(Color.entries.associateWith { Lab(40.0 + it.ordinal, it.ordinal * 7.0, -it.ordinal * 3.0) })
        runBlocking { repository.save(stored) }
        quickScanActivity { _, model ->
            settle(model)
            assertEquals(stored, (runBlocking { repository.load() } as CalibrationLoad.Loaded).calibration)
            assertEquals(stored, camera.savedCalibration())
            show(listOf(Face.U))
            settle(model)
            rule.runOnIdle {
                model.phase =
                    GuidedScanPhase.Review(
                        dev.cubentia.domain.recognition
                            .ScanReview(List(54) { null }, 0),
                        offerCalibration = true,
                    )
            }
            rule.onNodeWithTag("review:calibrate:offer").performScrollTo().performClick()
            rule.onNodeWithTag("review:calibrate:confirm").performClick()
            settle(model)
            rule.runOnIdle {
                val phase = model.phase as GuidedScanPhase.Calibration
                var session = phase.session
                while (session.current != null) {
                    session = session.offer(CellReading(ScanRouteTest.labs.getValue(session.current!!), true)).keep()
                }
                model.phase = phase.copy(session = session)
            }
            rule.onNodeWithTag("calibration:save").performScrollTo().performClick()
            rule.awaitSynced {
                model.saved != stored && !model.saving
            }
            settle(model)
            val saved = checkNotNull(model.saved)
            assertEquals(ScanRouteTest.labs, saved.centers)
            assertEquals(saved, camera.savedCalibration())
        }
    }

    @Test fun theCameraReadsNoCalibrationWhenOnlyRunScanColoursArePresent() {
        // Story 10.37 E9: the run's start-scan colours never reach the continuous mapper.
        val app = RuntimeEnvironment.getApplication()
        val colors = CalibrationCenters(ScanRouteTest.labs)
        val intent = RunScanColorsExtra.put(launcher.quickScanIntent(app), colors)
        val scan = setupScan(intent)
        try {
            val model = ViewModelProvider(scan.get())[GuidedScanViewModel::class.java]
            waitForCamera(continuous = true)
            assertEquals(colors, model.runScan)
            assertNull(model.saved)
            assertNull(camera.savedCalibration())
        } finally {
            scan.pause().stop().destroy()
        }
    }

    @Test fun aCalibrationSavedFromAReviewWhileTheDetectorIsUnavailableReturnsToTheCard() {
        quickScanActivity { _, model ->
            show(listOf(Face.U))
            settle(model)
            rule.runOnIdle {
                model.phase =
                    GuidedScanPhase.Review(
                        dev.cubentia.domain.recognition
                            .ScanReview(List(54) { null }, 0),
                        offerCalibration = true,
                    )
            }
            rule.onNodeWithTag("review:calibrate:offer").performScrollTo().performClick()
            rule.onNodeWithTag("review:calibrate:confirm").performClick()
            settle(model)
            rule.runOnIdle {
                val phase = model.phase as GuidedScanPhase.Calibration
                var session = phase.session
                while (session.current != null) {
                    session = session.offer(CellReading(ScanRouteTest.labs.getValue(session.current!!), true)).keep()
                }
                model.phase = phase.copy(session = session)
            }
            unavailable = true
            rule.onNodeWithTag("calibration:save").performScrollTo().performClick()
            rule.awaitSynced {
                model.saved != null && !model.saving
            }
            settle(model)
            assertUnavailableCard(model)
            assertEquals(1, enginesCreated)
        }
    }

    @Test fun unavailableNeverReplacesAnOpenDiscardQuestionAndShowsOnTheNextFrameAfterCancel() {
        quickScanActivity { scan, model ->
            showThreeFullyReadFaces()
            val before = model.continuous
            // The question opens after the analyzer saw the unavailable frame and before the main thread handles it.
            feedUnavailable { scan.get().onBackPressedDispatcher.onBackPressed() }
            settle(model)
            assertQuickScanDiscardCopy()
            assertEquals(GuidedScanPhase.Continuous, model.phase)
            rule.onNodeWithTag("quickScanUnavailable").assertDoesNotExist()
            // With the question open no frame is handled at all.
            feedUnavailable()
            settle(model)
            assertQuickScanDiscardCopy()
            assertEquals(GuidedScanPhase.Continuous, model.phase)
            rule.onNodeWithTag("quickScanUnavailable").assertDoesNotExist()
            rule.onNodeWithTag("scan:discard:cancel").performClick()
            rule.waitForIdle()
            rule.onNodeWithTag("scan:discard").assertDoesNotExist()
            rule.onNodeWithTag("quickScan:continuous").assertIsDisplayed()
            feedUnavailable()
            settle(model)
            assertUnavailableCard(model)
            assertEquals(before, model.continuous)
        }
    }

    @Test fun reviewAndCorrectAndCompletionNeverRunFromTheCard() {
        quickScanActivity { _, model ->
            showStalled()
            assertTrue(model.continuous.reviewAndCorrectOffered())
            feedUnavailable()
            settle(model)
            assertUnavailableCard(model)
            val exportsBefore = exports
            // A tap left over from the live scan, landing after the card replaced it.
            model.reviewAndCorrect()
            assertTrue(!model.busy)
            settle(model)
            assertEquals(exportsBefore, exports)
            assertUnavailableCard(model)
            model.completeContinuous()
            assertTrue(!model.busy)
            settle(model)
            assertEquals(exportsBefore, exports)
            assertUnavailableCard(model)
        }
    }

    @Test fun rotationKeepsTheCardTheMapAndTheEngineAndStartsNoCamera() {
        quickScanActivity { scan, model ->
            showThreeFullyReadFaces()
            val before = model.continuous
            feedUnavailable()
            settle(model)
            assertUnavailableCard(model)
            val engine = model.engine
            val starts = camera.starts
            val previews = camera.previews
            scan.recreate()
            waitForUnavailableCard()
            settle(model)
            assertTrue(ViewModelProvider(scan.get())[GuidedScanViewModel::class.java] === model)
            assertUnavailableCard(model)
            assertTrue(model.engine === engine)
            assertEquals(1, enginesCreated)
            assertEquals(0, engineResets)
            assertEquals(before, model.continuous)
            assertEquals(starts, camera.starts)
            assertEquals(previews, camera.previews)
        }
    }

    @Test fun scanFaceByFaceOnTheCardOfAReopenedQuickScanStartsTheGuidedCameraAndBackReturnsToTheCard() {
        unavailable = true
        quickScanActivity(ready = ::waitForUnavailableCard) { scan, model ->
            rule.awaitSynced {
                model.calibrationLoaded
            }
            settle(model)
            assertUnavailableCard(model)
            assertEquals(0, camera.starts)
            rule.onNodeWithText("Scan face by face").performClick()
            settle(model)
            // Nothing was mapped, so Guided asks for all six faces, on a camera that starts here for the first time.
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 1 of 6")
            waitForCamera(continuous = false)
            assertTrue(camera.starts > 0)
            assertTrue(model.handoff?.faces?.isEmpty() == true)
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            assertUnavailableCard(model)
            assertEquals(1, enginesCreated)
        }
    }

    @Test fun anUnavailableFrameCannotInterruptAnExportAndBackFromEarlyReviewReturnsToTheCard() {
        quickScanActivity { scan, model ->
            showStalled()
            val before = model.continuous
            // *Review and Correct* starts its export after the analyzer saw the frame and before main handles it; the export
            // is held on the analyzer until main has handled the frame, so it is still in flight then.
            val gate = java.util.concurrent.CountDownLatch(1)
            exportGate = gate
            try {
                feedUnavailable {
                    model.reviewAndCorrect()
                    assertTrue(model.busy)
                }
            } finally {
                gate.countDown()
                exportGate = null
            }
            settle(model)
            assertTrue(earlyReview(model).early)
            if (rule.onAllNodesWithTag("review:coach").fetchSemanticsNodes().isNotEmpty()) rule.onNodeWithTag("review:coach").performClick()
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            assertUnavailableCard(model)
            assertEquals(before, model.continuous)
        }
    }

    /** GH #390 (PO decision 2026-12-03): the real detector, over a fake inference session, behind the real engine factory. */
    @Test fun quickScanOpenedAgainAfterTheCardForThirtyFailedFramesRunsTheLiveScan() {
        val session = CountingStickerCenterSession()
        realEngines = ContinuousScanEngineModule.factory(session.detector, Optional.empty())
        val valid = makeBlankYuv(64, 48)
        // Fails conversion inside the detector.
        val short = makeBlankYuv(64, 48).apply { y.buffer.limit(1) }

        /** As the camera does: the bound engine reads [yuv] on the analyzer thread and the frame is delivered. */
        fun analyse(
            model: GuidedScanViewModel,
            yuv: YuvFrame,
            times: Int,
        ) {
            val engine = checkNotNull(camera.engine)
            lateinit var frame: ContinuousFrame
            model.analyzerExecutor.submit { repeat(times) { frame = engine.processFrame(yuv, 0, 64, 48) } }.get()
            camera.feed(ScanFrame(stats(Color.WHITE), 0, continuous = frame))
            settle(model)
        }
        lateinit var first: GuidedScanViewModel
        quickScanActivity { scan, model ->
            first = model
            analyse(model, valid, 1)
            analyse(model, short, LiteRtStickerCenterDetector.FAILED_FRAMES_LIMIT)
            waitForUnavailableCard()
            assertUnavailableCard(model)
            assertEquals(1, session.closes)
            rule.onNodeWithTag("scanClose").performClick()
            assertTrue(scan.get().isFinishing)
        }
        assertEquals(1, session.opens)
        // The next Quick Scan screen, opened from the same launcher intent.
        val next =
            setupScan(launcher.quickScanIntent(RuntimeEnvironment.getApplication()))
        try {
            waitForCamera(continuous = true)
            val model = ViewModelProvider(next.get())[GuidedScanViewModel::class.java]
            assertTrue(model !== first)
            assertEquals(GuidedScanPhase.Continuous, model.phase)
            analyse(model, valid, 1)
            assertEquals(GuidedScanPhase.Continuous, model.phase)
            rule.onNodeWithTag("quickScanUnavailable").assertDoesNotExist()
            assertEquals(2, session.opens)
            assertEquals(2, session.runs)
        } finally {
            next.pause().stop().destroy()
        }
    }

    /** GH #404 (PO decision 2026-12-03): the engine is closed when the scan screen is gone for good, not on a rotation. */
    @Test fun theEngineIsClosedWhenTheScanIsGoneAndNotOnARotation() {
        lateinit var gone: GuidedScanViewModel
        quickScanActivity { scan, model ->
            gone = model
            val engine = model.engine
            show(listOf(Face.U))
            scan.recreate()
            waitForCamera(continuous = true)
            settle(model)
            assertTrue(model.engine === engine)
            assertTrue(closedEngines.isEmpty())
        }
        assertTrue(gone.analyzerExecutor.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals(listOf(gone.engine), closedEngines.toList())
    }

    /** GH #404: the engine, and its hold on the detector, is made once even when the Activity is recreated mid-load. */
    @Test fun aRecreationBeforeTheCalibrationHasLoadedKeepsOneEngineAndClosesIt() {
        val scan =
            Robolectric.buildActivity(
                GuidedScanActivity::class.java,
                launcher.quickScanIntent(RuntimeEnvironment.getApplication()),
            )
        scan.create()
        val model = ViewModelProvider(scan.get())[GuidedScanViewModel::class.java]
        // The load ends on the analyzer thread; held there, it is still suspended across the recreation.
        val gate = java.util.concurrent.CountDownLatch(1)
        model.analyzerExecutor.submit { gate.await() }
        try {
            scan
                .start()
                .postCreate(null)
                .resume()
                .visible()
            scan.recreate()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(!model.calibrationLoaded)
            assertTrue(ViewModelProvider(scan.get())[GuidedScanViewModel::class.java] === model)
            gate.countDown()
            waitForCamera(continuous = true)
        } finally {
            gate.countDown()
            scan.pause().stop().destroy()
        }
        assertTrue(model.analyzerExecutor.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals(1, enginesCreated)
        assertEquals(listOf(model.engine), closedEngines.toList())
    }

    @Test fun theBaselineEngineIsClosedWhenItsRunEnds() {
        quickScanActivity { _, model ->
            val (pending, _) = startBaselineRun(model)
            val baseline = model.engine
            assertTrue(baseline !== pending)
            assertTrue(closedEngines.isEmpty())
            rule.runOnIdle { model.endBaseline {} }
            settle(model)
            assertTrue(model.engine === pending)
            assertEquals(listOf(baseline), closedEngines.toList())
        }
    }

    @Test fun aScanClosedDuringTheBaselineRunClosesBothEngines() {
        lateinit var gone: GuidedScanViewModel
        var both = emptySet<ContinuousScanEngine?>()
        quickScanActivity { _, model ->
            gone = model
            val (pending, _) = startBaselineRun(model)
            both = setOf(pending, model.engine)
        }
        assertTrue(gone.analyzerExecutor.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals(both, closedEngines.toSet())
        assertEquals(2, closedEngines.size)
    }

    /** GH #390: every frame failed before the detector, so the camera has no snapshot to deliver, only the notice. */
    @Test fun aFailedFrameNoticeWithAnUnavailableDetectorShowsTheCard() {
        quickScanActivity { _, model ->
            showThreeFullyReadFaces()
            val before = model.continuous
            unavailable = true
            camera.feed(ScanFrame(stats(Color.WHITE), 0, detectorFailed = true))
            settle(model)
            assertUnavailableCard(model)
            assertEquals(before, model.continuous)
        }
    }

    /** GH #390: a notice still on its way when the Learner left the live scan is no frame of the viewfinder. */
    @Test fun aFailedFrameNoticeOutsideTheLiveScanIsIgnored() {
        quickScanActivity { _, model ->
            showThreeFullyReadFaces()
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            waitForCamera(continuous = false)
            val phase = model.phase
            assertTrue(phase is GuidedScanPhase.Viewfinder)
            val meters = camera.meterCalls.size
            unavailable = true
            // Over long enough for a steady face to be captured, were the notice read as one.
            repeat(8) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
                camera.feed(ScanFrame(stats(Color.BLUE), 0, detectorFailed = true))
                settle(model)
            }
            assertEquals(phase, model.phase)
            assertEquals(meters, camera.meterCalls.size)
            assertNull(model.frozen)
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 1 of 3")
        }
    }

    /** The torch-off calibration kept beside [torchOnCalibration]: a little darker than the cube's own colours. */
    private val torchlessCalibration =
        CalibrationCenters(ScanRouteTest.labs.mapValues { (_, lab) -> Lab(lab.l - 5.0, lab.a, lab.b) }, torchOn = false)

    /** The latest one, saved with the torch lit; its centres are swapped in pairs, so whatever reads it shows. */
    private val torchOnCalibration =
        CalibrationCenters(
            ScanRouteTest.labs +
                mapOf(
                    Color.ORANGE to ScanRouteTest.labs.getValue(Color.YELLOW),
                    Color.YELLOW to ScanRouteTest.labs.getValue(Color.ORANGE),
                    Color.RED to ScanRouteTest.labs.getValue(Color.GREEN),
                    Color.GREEN to ScanRouteTest.labs.getValue(Color.RED),
                    Color.WHITE to ScanRouteTest.labs.getValue(Color.BLUE),
                    Color.BLUE to ScanRouteTest.labs.getValue(Color.WHITE),
                ),
            torchOn = true,
        )

    private fun storeCalibrations(torchless: Boolean = true) =
        runBlocking {
            if (torchless) repository.save(torchlessCalibration)
            repository.save(torchOnCalibration)
        }

    private fun dismissCoachMark() {
        if (rule.onAllNodesWithTag("review:coach").fetchSemanticsNodes().isNotEmpty()) rule.onNodeWithTag("review:coach").performClick()
    }

    /** Retakes the shown review's red face, every sticker read red, and returns the review it comes back to. */
    private fun retakeRedFace(model: GuidedScanViewModel): GuidedScanPhase.Review {
        dismissCoachMark()
        rule.onNodeWithTag("review:retakeFaces").performScrollTo().performClick()
        rule.onNodeWithTag("reviewNet:face:${Face.R.ordinal}").performClick()
        rule.onNodeWithTag("review:retake:start").performScrollTo().performClick()
        rule.awaitSynced {
            (model.phase as? GuidedScanPhase.Viewfinder)?.fromReview != null
        }
        waitForCamera(continuous = false)
        camera.feed(ScanFrame(stats(Color.RED), 0))
        shutter(model)
        rule.awaitSynced {
            model.phase is GuidedScanPhase.Review
        }
        return model.phase as GuidedScanPhase.Review
    }

    private fun redFace(review: GuidedScanPhase.Review) = review.review.stickers.subList(Face.R.ordinal * 9, Face.R.ordinal * 9 + 9)

    /** The review and its retake read the kept torch-off calibration, never the later torch-on one. */
    private fun assertReadsTheKeptCalibration(
        model: GuidedScanViewModel,
        review: GuidedScanPhase.Review,
    ) {
        assertEquals(torchlessCalibration.centers, review.calibration?.centers)
        assertEquals(false, review.calibration?.torchOn)
        val retaken = retakeRedFace(model)
        assertEquals(review.calibration, retaken.calibration)
        assertEquals(List(9) { Color.RED }, redFace(retaken))
    }

    private fun assertReadsUncalibrated(
        model: GuidedScanViewModel,
        review: GuidedScanPhase.Review,
    ) {
        assertNull(review.calibration)
        val retaken = retakeRedFace(model)
        assertNull(retaken.calibration)
        // One face alone cannot calibrate itself, so only its centre stays; the torch-on calibration would read it green.
        assertEquals(List(9) { Color.RED.takeIf { _ -> it == 4 } }, redFace(retaken))
    }

    private fun completedReviewWithoutOwnCentres(model: GuidedScanViewModel): GuidedScanPhase.Review {
        show(Face.entries, ContinuousScanCue.AllVerified, ownCentres = false)
        advanceHold(model)
        return model.phase as GuidedScanPhase.Review
    }

    private fun earlyReviewWithoutOwnCentres(model: GuidedScanViewModel): GuidedScanPhase.Review {
        show(Face.entries, ContinuousScanCue.ResolveConflict(Face.R), blanks = unread, conflicts = conflicted, ownCentres = false)
        return openEarlyReview(model).also { assertTrue(it.early) }
    }

    /** PO decision 2026-12-03: the live fallback still takes the latest, torch-on calibration; its tag rule judges it. */
    @Test fun theLiveFallbackStillReceivesATorchOnCalibrationWhileTheScanClassifiesWithTheKeptOne() {
        storeCalibrations()
        quickScanActivity { _, model ->
            rule.awaitSynced {
                model.calibrationLoaded
            }
            assertEquals(torchOnCalibration.centers, camera.savedCalibration()?.centers)
            assertEquals(true, camera.savedCalibration()?.torchOn)
            assertEquals(torchlessCalibration.centers, model.saved?.centers)
        }
    }

    @Test fun aCompletedReviewWithoutItsOwnCentresAndItsRetakeReadTheKeptTorchOffCalibration() {
        storeCalibrations()
        quickScanActivity { _, model -> assertReadsTheKeptCalibration(model, completedReviewWithoutOwnCentres(model)) }
    }

    @Test fun anEarlyReviewWithoutItsOwnCentresAndItsRetakeReadTheKeptTorchOffCalibration() {
        storeCalibrations()
        quickScanActivity { _, model -> assertReadsTheKeptCalibration(model, earlyReviewWithoutOwnCentres(model)) }
    }

    @Test fun aCompletedReviewWithOnlyATorchOnCalibrationSavedReadsWithNone() {
        storeCalibrations(torchless = false)
        quickScanActivity { _, model -> assertReadsUncalibrated(model, completedReviewWithoutOwnCentres(model)) }
    }

    @Test fun anEarlyReviewWithOnlyATorchOnCalibrationSavedReadsWithNone() {
        storeCalibrations(torchless = false)
        quickScanActivity { _, model -> assertReadsUncalibrated(model, earlyReviewWithoutOwnCentres(model)) }
    }

    @Test fun aReviewWithItsOwnSixCentresReadsThemWhateverIsSaved() {
        storeCalibrations()
        quickScanActivity { _, model ->
            assertEquals(CalibrationCenters(ScanRouteTest.labs), completedReview(model).calibration)
        }
    }

    @Test fun aHandOverThatAsksNoFaceAndItsRetakeReadTheKeptTorchOffCalibration() {
        storeCalibrations()
        quickScanActivity { _, model ->
            show(Face.entries, ownCentres = false)
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            assertReadsTheKeptCalibration(model, model.phase as GuidedScanPhase.Review)
        }
    }

    @Test fun aHandOverThatAsksNoFaceWithOnlyATorchOnCalibrationSavedReadsWithNone() {
        storeCalibrations(torchless = false)
        quickScanActivity { _, model ->
            show(Face.entries, ownCentres = false)
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            assertReadsUncalibrated(model, model.phase as GuidedScanPhase.Review)
        }
    }

    /** The up face's centre cannot be read, so the hand-over's review takes white from the saved calibration. */
    @Test fun theHandOverReviewAfterGuidedCapturesCompletesItsCentresFromTheKeptTorchOffCalibration() {
        storeCalibrations()
        quickScanActivity { _, model ->
            val review = captureTheHandOverWithAnUnreadableWhiteCentre(model)
            assertEquals(torchlessCalibration.centers.getValue(Color.WHITE), review.calibration?.centers?.get(Color.WHITE))
            assertReadsOn(model, review)
        }
    }

    private fun assertReadsOn(
        model: GuidedScanViewModel,
        review: GuidedScanPhase.Review,
    ) {
        val retaken = retakeRedFace(model)
        assertEquals(review.calibration, retaken.calibration)
        assertEquals(List(9) { Color.RED }, redFace(retaken))
    }

    private fun captureTheHandOverWithAnUnreadableWhiteCentre(model: GuidedScanViewModel): GuidedScanPhase.Review {
        startTheHandOverForLeftUpAndDown(model)
        // Asked in the plan's order: L, U, D.
        listOf(Color.ORANGE, Color.WHITE, Color.YELLOW).forEach { captureWithAnUnreadableWhiteCentre(model, it) }
        rule.awaitSynced {
            model.phase is GuidedScanPhase.Review
        }
        return model.phase as GuidedScanPhase.Review
    }

    private fun startTheHandOverForLeftUpAndDown(model: GuidedScanViewModel) {
        show(Face.entries, blanks = setOf(FaceSlot(Face.U, 0), FaceSlot(Face.L, 0), FaceSlot(Face.D, 0)), ownCentres = false)
        rule.onNodeWithTag("quickScan:faceByFace").performClick()
        settle(model)
        rule.onNodeWithTag("scanProgress").assertTextEquals("Face 1 of 3")
        waitForCamera(continuous = false)
    }

    private fun feedWithAnUnreadableWhiteCentre(color: Color) {
        val read = stats(color)
        val cells = read.cells.mapIndexed { i, cell -> if (color == Color.WHITE && i == 4) cell?.copy(plain = false) else cell }
        camera.feed(ScanFrame(read.copy(cells = cells), 0))
    }

    private fun captureWithAnUnreadableWhiteCentre(
        model: GuidedScanViewModel,
        color: Color,
    ) {
        feedWithAnUnreadableWhiteCentre(color)
        shutter(model)
    }

    @Test fun theHandOverReviewAfterGuidedCapturesWithOnlyATorchOnCalibrationSavedNeverReadsItsWhiteCentre() {
        storeCalibrations(torchless = false)
        quickScanActivity { _, model ->
            val review = captureTheHandOverWithAnUnreadableWhiteCentre(model)
            assertNull(review.calibration)
            assertEquals(Color.WHITE, review.review.stickers[Face.U.ordinal * 9])
        }
    }

    /**
     * GH #556: *Enter colors instead* on the hand-over viewfinder during the last asked face's freeze is ignored, so the
     * held review shows; its own *Enter colors instead* then carries every captured face. The compose clock is held so
     * the freeze cannot end by itself.
     */
    private fun enterColorsDuringTheLastCapturesFreeze(): List<Color?> {
        var stickers: List<Color?> = emptyList()
        quickScanActivity { scan, model ->
            startTheHandOverForLeftUpAndDown(model)
            captureWithAnUnreadableWhiteCentre(model, Color.ORANGE)
            captureWithAnUnreadableWhiteCentre(model, Color.WHITE)
            feedWithAnUnreadableWhiteCentre(Color.YELLOW)
            rule.mainClock.autoAdvance = false
            rule.onNodeWithTag("scanCapture").performClick()
            model.analyzerExecutor.submit {}.get()
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeByFrame()
            assertTrue(model.resultHeld)
            assertHandOver(model)
            assertEquals(3, (model.phase as GuidedScanPhase.Viewfinder).captured.size)
            rule.onNodeWithTag("scanEnterColors").performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(scan.get().isFinishing)
            assertTrue(model.resultHeld)
            rule.runOnIdle { model.frozen?.let { model.endFreeze(it.id) } }
            rule.mainClock.autoAdvance = true
            settle(model)
            assertTrue("${model.phase}", model.phase is GuidedScanPhase.Review)
            rule.onNodeWithTag("review:enterColors").performScrollTo().performClick()
            settle(model)
            stickers = checkNotNull((outcome(scan.get()) as ScanOutcome.FellBackToEditor).stickers)
        }
        return stickers
    }

    /** The up face's first sticker was never read by Quick Scan, so only the hand-over's capture can fill it. */
    @Test fun enterColorsDuringTheHandOversLastFreezeWaitsForTheReviewReadWithTheKeptTorchOffCalibration() {
        storeCalibrations()
        assertEquals(Color.WHITE, enterColorsDuringTheLastCapturesFreeze()[Face.U.ordinal * 9])
    }

    /** With none kept, white is derived from the stickers themselves, never taken from the torch-on calibration. */
    @Test fun enterColorsDuringTheHandOversLastFreezeWithOnlyATorchOnCalibrationSavedNeverReadsIt() {
        storeCalibrations(torchless = false)
        assertEquals(Color.WHITE, enterColorsDuringTheLastCapturesFreeze()[Face.U.ordinal * 9])
    }

    /** *Enter colors instead* from the hand-over's review, after a retake of its red face: what the Editor is given. */
    private fun enterColorsFromTheHandOverReview(): List<Color?> {
        var stickers: List<Color?> = emptyList()
        quickScanActivity { scan, model ->
            show(Face.entries, ownCentres = false)
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            retakeRedFace(model)
            rule.onNodeWithTag("review:enterColors").performScrollTo().performClick()
            settle(model)
            stickers = checkNotNull((outcome(scan.get()) as ScanOutcome.FellBackToEditor).stickers)
        }
        return stickers
    }

    private fun redStickers(stickers: List<Color?>) = stickers.subList(Face.R.ordinal * 9, Face.R.ordinal * 9 + 9)

    @Test fun enterColorsFromTheHandOverReviewKeepsWhatTheKeptTorchOffCalibrationRead() {
        storeCalibrations()
        assertEquals(List(9) { Color.RED }, redStickers(enterColorsFromTheHandOverReview()))
    }

    @Test fun enterColorsFromTheHandOverReviewWithOnlyATorchOnCalibrationSavedNeverReadsIt() {
        storeCalibrations(torchless = false)
        val stickers = redStickers(enterColorsFromTheHandOverReview())
        assertEquals(List(8) { null }, stickers.filterIndexed { index, _ -> index != 4 })
    }

    @Test fun aTorchOnCalibrationSavedFromAReviewReachesTheLiveFallbackAndTheScanKeepsItsTorchOffOne() {
        camera.flash = true
        runBlocking { repository.save(torchlessCalibration) }
        quickScanActivity { _, model ->
            completedReview(model)
            calibrateFromTheReview(model, torch = true)
            val stored = storedCalibration()
            assertEquals(true, stored?.torchOn)
            assertEquals(stored, camera.savedCalibration())
            assertEquals(torchlessCalibration.centers, model.saved?.centers)
            assertReadsTheKeptCalibration(model, completedReviewWithoutOwnCentres(model))
        }
    }

    @Test fun aTorchOffCalibrationSavedFromAReviewIsReadByTheLiveFallbackAndTheNextReview() {
        storeCalibrations()
        quickScanActivity { _, model ->
            completedReview(model)
            // No flash unit: the new calibration is tagged torch-off.
            calibrateFromTheReview(model)
            val stored = (runBlocking { repository.load() } as CalibrationLoad.Loaded).calibration
            assertEquals(CalibrationCenters(ScanRouteTest.labs, torchOn = false), stored)
            assertEquals(stored, camera.savedCalibration())
            assertEquals(stored, model.saved)
            assertEquals(stored, completedReviewWithoutOwnCentres(model).calibration)
        }
    }

    private fun advanceHold(model: GuidedScanViewModel) {
        settle(model)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1001))
        rule.mainClock.advanceTimeBy(1001)
        settle(model)
    }

    private fun outcome(scan: GuidedScanActivity): ScanOutcome {
        val shadow = shadowOf(scan)
        return ScanFlowContract.decode(shadow.resultCode, shadow.resultIntent)
    }

    /**
     * Six sides mapped with U, F and R fully read and one unread sticker on each of B, L and D, so the hand-over keeps
     * U, F and R. (Below six sides the mapper commits centres only, and no face is kept.)
     */
    private fun showThreeFullyReadFaces() = show(Face.entries, blanks = unreadOutsideTheKeptFaces)

    private val unreadOutsideTheKeptFaces = setOf(FaceSlot(Face.B, 0), FaceSlot(Face.L, 0), FaceSlot(Face.D, 0))

    private fun threeFullyReadFacesHandoff() = testHandoff(Face.entries, blanks = unreadOutsideTheKeptFaces)

    @Test fun scanFaceByFaceBelowSixSidesAsksForEveryCentreOnlyFaceAndTheReviewHasNoBlanks() {
        quickScanActivity { scan, model ->
            // As the mapper exports three sides: the centres only, eight unread stickers on each mapped face.
            show(listOf(Face.U, Face.F, Face.R), centresOnly = true)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 3/6")
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 1 of 6")
            waitForCamera(continuous = false)
            listOf(Color.GREEN, Color.RED, Color.BLUE, Color.ORANGE, Color.WHITE, Color.YELLOW).forEach { color ->
                camera.feed(ScanFrame(stats(color), 0))
                shutter(model)
            }
            rule.awaitSynced {
                model.phase is GuidedScanPhase.Review
            }
            // No sticker is left blank, so the scan can be accepted.
            assertTrue((model.phase as GuidedScanPhase.Review).review.blanks.isEmpty())
            if (rule.onAllNodesWithTag("review:coach").fetchSemanticsNodes().isNotEmpty()) {
                rule.onNodeWithTag("review:coach").performClick()
            }
            rule.onNodeWithTag("review:accept").performScrollTo().performClick()
            assertEquals(ScanOutcome.Accepted(CubeState.SOLVED), outcome(scan.get()))
            val run = quickScanRuns().single()
            assertTrue(run, " fallbackFaces=6 " in "$run " && " outcome=ACCEPTED " in "$run ")
        }
    }

    @Test fun scanFaceByFaceWithThreeFullyReadFacesAsksOnlyTheOtherFacesAndAccepts() {
        quickScanActivity { scan, model ->
            rule.onNodeWithTag("quickScan:faceByFace").assertIsDisplayed()
            showThreeFullyReadFaces()
            rule.onNodeWithTag("quickScan:faceByFace").assertIsDisplayed().performClick()
            settle(model)
            rule.onNodeWithTag("quickScan:counter").assertDoesNotExist()
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 1 of 3")
            rule.onNodeWithText("Show the blue center.").assertIsDisplayed()
            // Close in the hand-over with kept faces asks first; Cancel keeps the hand-over exactly.
            rule.onNodeWithTag("scanClose").performClick()
            rule.onNodeWithTag("scan:discard").assertIsDisplayed()
            assertTrue(!scan.get().isFinishing)
            rule.onNodeWithTag("scan:discard:cancel").performClick()
            rule.waitForIdle()
            rule.onNodeWithTag("scan:discard").assertDoesNotExist()
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 1 of 3")
            listOf(Face.U, Face.F, Face.R).forEach {
                rule.onNodeWithTag("scanNetFace:${it.name}").assert(SemanticsMatcher.expectValue(ScanNetFaceCaptured, true))
            }
            waitForCamera(continuous = false)
            listOf(Color.BLUE, Color.ORANGE, Color.YELLOW).forEach { color ->
                camera.feed(ScanFrame(stats(color), 0))
                shutter(model)
            }
            // Retake faces runs from the combined Quick Scan review (Story 10.16) and returns to it.
            rule.awaitSynced { model.phase is GuidedScanPhase.Review }
            if (rule.onAllNodesWithTag("review:coach").fetchSemanticsNodes().isNotEmpty()) {
                rule.onNodeWithTag("review:coach").performClick()
            }
            rule.onNodeWithTag("review:retakeFaces").performScrollTo().performClick()
            rule.onNodeWithTag("reviewNet:face:${Face.F.ordinal}").performClick()
            rule.onNodeWithTag("review:retake:start").performScrollTo().performClick()
            rule.awaitSynced {
                (model.phase as? GuidedScanPhase.Viewfinder)?.fromReview != null
            }
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 1 of 1")
            waitForCamera(continuous = false)
            camera.feed(ScanFrame(stats(Color.GREEN), 0))
            shutter(model)
            rule.awaitSynced {
                model.phase is GuidedScanPhase.Review
            }
            rule.onNodeWithTag("review:accept").performScrollTo().performClick()
            val result = shadowOf(scan.get())
            assertEquals(ScanOutcome.Accepted(CubeState.SOLVED), ScanFlowContract.decode(result.resultCode, result.resultIntent))
            val run = quickScanRuns().single()
            assertTrue(run, " fallbackFaces=3 " in "$run " && " outcome=ACCEPTED " in "$run ")
            // A scan that never opened an early review carries no such mark.
            assertTrue(run, "earlyReview" !in run)
        }
    }

    /** The activity's Quick Scan run lines (debug diagnostics): one per finished scan. */
    private fun quickScanRuns() = ShadowLog.getLogsForTag(ScanDiagnostics.TAG).map { it.msg }.filter { it.startsWith("quickScan run ") }

    /** The haptics performed on the views of [activity]'s window (Robolectric keeps the last one of each view). */
    private fun hapticsPerformed(activity: GuidedScanActivity): List<Int> {
        val views = mutableListOf<View>(activity.window.decorView)
        var index = 0
        while (index < views.size) {
            (views[index++] as? ViewGroup)?.let { group -> repeat(group.childCount) { views += group.getChildAt(it) } }
        }
        return views.map { shadowOf(it).lastHapticFeedbackPerformed() }.filter { it != -1 }
    }

    @Test fun aNewlyMappedSidePlaysOneHapticThroughTheActivity() {
        quickScanActivity { scan, model ->
            settle(model)
            assertEquals(emptyList<Int>(), hapticsPerformed(scan.get()))
            show(listOf(Face.U))
            settle(model)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 1/6")
            assertEquals(listOf(HapticFeedbackConstants.KEYBOARD_TAP), hapticsPerformed(scan.get()))
        }
    }

    @Test fun theDiscardQuestionHoldsACompletedScanUntilItIsCancelled() {
        quickScanActivity { _, model ->
            show(Face.entries, ContinuousScanCue.AllVerified)
            rule.onNodeWithTag("scanClose").performClick()
            assertQuickScanDiscardCopy()
            // The 1000 ms hold ends with the question open: no review until the Learner answers.
            advanceHold(model)
            rule.onNodeWithTag("scan:discard").assertIsDisplayed()
            rule.onNodeWithTag("quickScan:count").assertExists()
            rule.onNodeWithTag("review:accept").assertDoesNotExist()
            assertEquals(GuidedScanPhase.Continuous, model.phase)
            rule.onNodeWithTag("scan:discard:cancel").performClick()
            advanceHold(model)
            rule.onNodeWithTag("scan:discard").assertDoesNotExist()
            rule.onNodeWithTag("review:accept").assertExists()
        }
    }

    private fun assertQuickScanDiscardCopy() {
        rule.onNodeWithTag("scan:discard").assertIsDisplayed()
        rule.onNodeWithText("Discard this scan?").assertIsDisplayed()
        rule.onNodeWithText("Discard the faces you captured?").assertDoesNotExist()
        rule.onNodeWithTag("scan:discard:cancel").assertTextEquals("Cancel")
    }

    @Test fun closeWithNothingCapturedCancelsAtOnce() {
        quickScanActivity { scan, _ ->
            rule.onNodeWithTag("scanClose").performClick()
            rule.waitForIdle()
            rule.onNodeWithTag("scan:discard").assertDoesNotExist()
            assertTrue(scan.get().isFinishing)
            val result = shadowOf(scan.get())
            assertEquals(ScanOutcome.Cancelled, ScanFlowContract.decode(result.resultCode, result.resultIntent))
            val run = quickScanRuns().single()
            assertTrue(run, " fallbackFaces=0 " in "$run " && " outcome=CANCELLED " in "$run ")
        }
    }

    @Test fun aCalibrationFromSettingsStartsWithTheTorchOffAndASaveWithTheTorchTurnedOnIsTaggedSo() {
        camera.flash = true
        val intent = launcher.calibrationIntent(RuntimeEnvironment.getApplication())
        val scan = setupScan(intent)
        try {
            waitForCamera(continuous = false)
            val model = ViewModelProvider(scan.get())[GuidedScanViewModel::class.java]
            assertTrue(model.phase is GuidedScanPhase.Calibration)
            camera.feed(ScanFrame(stats(Color.WHITE), 0))
            settle(model)
            rule
                .onNodeWithTag("quickScan:torch")
                .assertIsDisplayed()
                .assert(hasText("Torch off"))
                .performClick()
            settle(model)
            rule.onNodeWithTag("quickScan:torch").assert(hasText("Torch on"))
            assertEquals(true, camera.torchCalls.lastOrNull())
            rule.runOnIdle {
                val phase = model.phase as GuidedScanPhase.Calibration
                var session = phase.session
                while (session.current != null) {
                    session = session.offer(CellReading(ScanRouteTest.labs.getValue(session.current!!), true)).keep()
                }
                model.phase = phase.copy(session = session)
            }
            rule.onNodeWithTag("calibration:save").performScrollTo().performClick()
            rule.awaitSynced {
                model.saved != null && !model.saving
            }
            assertEquals(true, model.saved?.torchOn)
        } finally {
            scan.pause().stop().destroy()
        }
    }

    /** PO decision 2026-12-05: saved with its defaults, so the next scan's review classifies with it. */
    @Test fun aCalibrationFromSettingsSavedWithItsDefaultsIsReadByTheNextQuickScanReview() {
        storeCalibrations()
        camera.flash = true
        val scan = setupScan(launcher.calibrationIntent(RuntimeEnvironment.getApplication()))
        try {
            waitForCamera(continuous = false)
            saveCalibrationWithItsDefaults(ViewModelProvider(scan.get())[GuidedScanViewModel::class.java])
            rule.awaitSynced { scan.get().isFinishing }
        } finally {
            scan.pause().stop().destroy()
        }
        val stored = storedCalibration()
        assertEquals(CalibrationCenters(ScanRouteTest.labs, torchOn = false), stored)
        quickScanActivity { _, model ->
            val review = completedReviewWithoutOwnCentres(model)
            assertEquals(stored, review.calibration)
            assertEquals(stored, retakeRedFace(model).calibration)
        }
    }

    @Test fun aCalibrationSavedWithItsDefaultsFromARetakesReviewIsReadByTheNextReview() {
        storeCalibrations()
        camera.flash = true
        quickScanActivity { _, model ->
            completedReviewWithoutOwnCentres(model)
            val retaken = retakeRedFace(model)
            openCalibrationFromTheReview(model, retaken)
            saveCalibrationWithItsDefaults(model)
            awaitTheLiveScan(model)
            val stored = storedCalibration()
            assertEquals(CalibrationCenters(ScanRouteTest.labs, torchOn = false), stored)
            assertEquals(stored, camera.savedCalibration())
            assertEquals(stored, completedReviewWithoutOwnCentres(model).calibration)
        }
    }

    @Test fun aCalibrationSavedWithItsDefaultsFromTheHandOverReviewIsReadByTheNextHandOverReview() {
        storeCalibrations()
        camera.flash = true
        quickScanActivity { _, model ->
            show(Face.entries, ownCentres = false)
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            dismissCoachMark()
            openCalibrationFromTheReview(model, model.phase as GuidedScanPhase.Review)
            saveCalibrationWithItsDefaults(model)
            awaitTheLiveScan(model)
            val stored = storedCalibration()
            assertEquals(CalibrationCenters(ScanRouteTest.labs, torchOn = false), stored)
            show(Face.entries, ownCentres = false)
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            val next = model.phase as GuidedScanPhase.Review
            assertEquals(stored, next.calibration)
            assertEquals(stored, retakeRedFace(model).calibration)
        }
    }

    private fun storedCalibration() = (runBlocking { repository.load() } as CalibrationLoad.Loaded).calibration

    /** Takes [review]'s calibration offer, as the Learner does. */
    private fun openCalibrationFromTheReview(
        model: GuidedScanViewModel,
        review: GuidedScanPhase.Review,
    ) {
        rule.runOnIdle { model.phase = review.copy(offerCalibration = true) }
        rule.onNodeWithTag("review:calibrate:offer").performScrollTo().performClick()
        rule.onNodeWithTag("review:calibrate:confirm").performClick()
        settle(model)
        waitForCamera(continuous = false)
    }

    /** On a camera with a flash unit: the torch shows and is off; all six swatches are kept and saved untouched. */
    private fun saveCalibrationWithItsDefaults(model: GuidedScanViewModel) {
        camera.feed(ScanFrame(stats(Color.WHITE), 0))
        settle(model)
        assertEquals(true, model.hasFlash)
        rule.onNodeWithTag("quickScan:torch").assertIsDisplayed().assert(hasText("Torch off"))
        assertTrue(true !in camera.torchCalls.takeLast(1))
        rule.runOnIdle {
            val phase = model.phase as GuidedScanPhase.Calibration
            var session = phase.session
            while (session.current != null) {
                session = session.offer(CellReading(ScanRouteTest.labs.getValue(session.current!!), true)).keep()
            }
            model.phase = phase.copy(session = session)
        }
        rule.onNodeWithTag("calibration:save").performScrollTo().performClick()
    }

    private fun awaitTheLiveScan(model: GuidedScanViewModel) {
        rule.awaitSynced { model.phase == GuidedScanPhase.Continuous && !model.saving }
        settle(model)
        waitForCamera(continuous = true)
    }

    @Test fun aCalibrationOpenedFromTheReviewStartsWithTheTorchOffAndATorchOnSaveRestartsTheScan() {
        camera.flash = true
        quickScanActivity { _, model ->
            show(listOf(Face.U))
            settle(model)
            rule.onNodeWithTag("quickScan:torch").assert(hasText("Torch off"))
            settle(model)
            assertEquals(false, model.torchOn)
            rule.runOnIdle {
                model.phase =
                    GuidedScanPhase.Review(
                        dev.cubentia.domain.recognition
                            .ScanReview(List(54) { null }, 0),
                        offerCalibration = true,
                    )
            }
            rule.onNodeWithTag("review:calibrate:offer").performScrollTo().performClick()
            rule.onNodeWithTag("review:calibrate:confirm").performClick()
            settle(model)
            assertTrue(model.phase is GuidedScanPhase.Calibration)
            assertEquals(false, model.torchOn)
            waitForCamera(continuous = false)
            camera.feed(ScanFrame(stats(Color.WHITE), 0))
            settle(model)
            rule.onNodeWithTag("quickScan:torch").assert(hasText("Torch off")).performClick()
            settle(model)
            assertEquals(true, model.torchOn)
            // Saving it restarts Quick Scan: an empty map, the engine reset, the torch off, and frames analysed again.
            rule.runOnIdle {
                val phase = model.phase as GuidedScanPhase.Calibration
                var session = phase.session
                while (session.current != null) {
                    session = session.offer(CellReading(ScanRouteTest.labs.getValue(session.current!!), true)).keep()
                }
                model.phase = phase.copy(session = session)
            }
            val resets = engineResets
            rule.onNodeWithTag("calibration:save").performScrollTo().performClick()
            // Saved with the torch lit and nothing torch-less before it: only the live fallback has one (PO 2026-12-03).
            rule.awaitSynced {
                model.liveSaved != null && !model.saving
            }
            settle(model)
            assertEquals(true, camera.savedCalibration()?.torchOn)
            assertNull(model.saved)
            assertEquals(GuidedScanPhase.Continuous, model.phase)
            assertEquals(resets + 1, engineResets)
            assertEquals(1, enginesCreated)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 0/6")
            rule.onNodeWithTag("quickScan:torch").assert(hasText("Torch off"))
            assertEquals(false, model.torchOn)
            waitForCamera(continuous = true)
            assertEquals(false, camera.torchCalls.last())
            assertTrue(!model.analysisHeld && !model.busy)
            show(listOf(Face.U, Face.F))
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 2/6")
        }
    }

    /**
     * Takes the shown review's calibration offer, keeps all six swatches and saves, turning the torch on first when
     * [torch]; the live scan comes back empty.
     */
    private fun calibrateFromTheReview(
        model: GuidedScanViewModel,
        torch: Boolean = false,
    ) {
        rule.runOnIdle { model.phase = (model.phase as GuidedScanPhase.Review).copy(offerCalibration = true) }
        rule.onNodeWithTag("review:calibrate:offer").performScrollTo().performClick()
        rule.onNodeWithTag("review:calibrate:confirm").performClick()
        settle(model)
        rule.runOnIdle {
            if (torch) model.torchOn = true
            val phase = model.phase as GuidedScanPhase.Calibration
            var session = phase.session
            while (session.current != null) {
                session = session.offer(CellReading(ScanRouteTest.labs.getValue(session.current!!), true)).keep()
            }
            model.phase = phase.copy(session = session)
        }
        if (torch) rule.awaitSynced { camera.torchCalls.lastOrNull() == true }
        rule.onNodeWithTag("calibration:save").performScrollTo().performClick()
        rule.awaitSynced { model.phase == GuidedScanPhase.Continuous && !model.saving }
        settle(model)
        waitForCamera(continuous = true)
    }

    private fun completedReview(model: GuidedScanViewModel): GuidedScanPhase.Review {
        show(Face.entries, ContinuousScanCue.AllVerified)
        advanceHold(model)
        if (rule.onAllNodesWithTag("review:coach").fetchSemanticsNodes().isNotEmpty()) rule.onNodeWithTag("review:coach").performClick()
        return model.phase as GuidedScanPhase.Review
    }

    /** GH #499: a calibration saved from an early review takes that review's corrections with it. */
    @Test fun aCalibrationSavedFromAnEarlyReviewDoesNotCarryItsCorrectionsOn() {
        quickScanActivity { _, model ->
            showStalled()
            openEarlyReview(model)
            paint(Color.RED)
            assertEquals(mapOf(11 to Color.RED), earlyReview(model).corrections)
            calibrateFromTheReview(model)
            val later = completedReview(model)
            assertTrue(later.corrections.isEmpty())
            assertTrue(!later.edited)
            assertEquals(CubeState.SOLVED.toFacelets().colors, later.review.stickers)
        }
    }

    /** GH #499: an early review's calibration keeps what an earlier completed review's save kept, and nothing more. */
    @Test fun anEarlyReviewsCalibrationKeepsAnEarlierCompletedReviewsCorrections() {
        quickScanActivity { _, model ->
            val first = completedReview(model)
            rule.runOnIdle { model.phase = first.copy(corrections = mapOf(0 to Color.RED), edited = true) }
            calibrateFromTheReview(model)
            showStalled()
            openEarlyReview(model)
            assertEquals(mapOf(0 to Color.RED), earlyReview(model).corrections)
            paint(Color.GREEN)
            assertEquals(2, earlyReview(model).corrections.size)
            calibrateFromTheReview(model)
            val later = completedReview(model)
            assertEquals(mapOf(0 to Color.RED), later.corrections)
            assertEquals(Color.RED, later.review.stickers[0])
        }
    }

    @Test fun rotationKeepsTheTorchChoiceTheMapAndTheEngine() {
        camera.flash = true
        quickScanActivity { scan, model ->
            show(listOf(Face.U, Face.R))
            rule.onNodeWithTag("quickScan:torch").assert(hasText("Torch off")).performClick()
            settle(model)
            rule.onNodeWithTag("quickScan:torch").assert(hasText("Torch on"))
            val engine = model.engine
            scan.recreate()
            waitForCamera(continuous = true)
            settle(model)
            // The same scan session: its ViewModel, engine and map; and the Learner's torch choice, still lit.
            assertTrue(ViewModelProvider(scan.get())[GuidedScanViewModel::class.java] === model)
            assertTrue(model.engine === engine)
            assertEquals(1, enginesCreated)
            assertEquals(0, engineResets)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 2/6")
            rule.onNodeWithTag("quickScan:torch").assert(hasText("Torch on"))
            assertEquals(true, model.torchOn)
            assertEquals(true, camera.torchCalls.last())
        }
    }

    @Test fun enterColorsInTheHandOverWithNoGuidedCaptureReturnsTheKeptFaces() {
        val faces = listOf(Face.U, Face.F, Face.R)
        quickScanActivity { scan, model ->
            showThreeFullyReadFaces()
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 1 of 3")
            rule.onNodeWithTag("scanEnterColors").performClick()
            settle(model)
            // GH #499: the three faces not kept come too, as far as Quick Scan read them.
            assertEquals(ScanOutcome.FellBackToEditor(threeFullyReadFacesHandoff().toFallbackStickers()), outcome(scan.get()))
            assertTrue(checkNotNull(threeFullyReadFacesHandoff().toFallbackStickers()).count { it != null } > faces.size * 9)
        }
    }

    /** GH #499: no face kept and none captured: the Editor gets what the live screen's button would have given. */
    @Test fun enterColorsInAHandOverThatKeptNoFaceSeedsWhatQuickScanRead() {
        // One sticker unread on each face, so none is kept; the rest were read (GH #508: centres alone seed nothing).
        val faces = listOf(Face.U, Face.F, Face.R)
        val unread = faces.mapTo(mutableSetOf()) { FaceSlot(it, 0) }
        quickScanActivity { scan, model ->
            show(faces, blanks = unread)
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 1 of 6")
            rule.onNodeWithTag("scanEnterColors").performClick()
            settle(model)
            val expected = testHandoff(faces, blanks = unread).toFallbackStickers()
            assertEquals(24, expected.count { it != null })
            assertEquals(ScanOutcome.FellBackToEditor(expected), outcome(scan.get()))
        }
    }

    /** GH #556: the camera fails during the hand-over: the card's button still carries what was scanned. */
    @Test fun enterColorsOnTheCameraUnavailableCardDuringAHandOverReturnsTheScannedStickers() {
        quickScanActivity { scan, model ->
            showThreeFullyReadFaces()
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            waitForCamera(continuous = false)
            rule.runOnIdle { camera.fail() }
            settle(model)
            assertEquals(GuidedScanPhase.Unavailable, model.phase)
            rule.onNodeWithText("Enter colors instead").performClick()
            settle(model)
            assertEquals(ScanOutcome.FellBackToEditor(threeFullyReadFacesHandoff().toFallbackStickers()), outcome(scan.get()))
        }
    }

    /** GH #556: a face captured in the hand-over survives the camera failure too. */
    @Test fun enterColorsOnTheCameraUnavailableCardAfterAGuidedCaptureReturnsThatFace() {
        quickScanActivity { scan, model ->
            showThreeFullyReadFaces()
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            waitForCamera(continuous = false)
            camera.feed(ScanFrame(stats(Color.BLUE), 0))
            shutter(model)
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 2 of 3")
            rule.runOnIdle { camera.fail() }
            settle(model)
            rule.onNodeWithText("Enter colors instead").performClick()
            settle(model)
            val stickers = checkNotNull((outcome(scan.get()) as ScanOutcome.FellBackToEditor).stickers)
            assertEquals(Color.BLUE, stickers[Face.B.ordinal * 9 + 4])
            val solved = CubeState.SOLVED.toFacelets().colors
            listOf(Face.U, Face.F, Face.R).forEach { face ->
                val from = face.ordinal * 9
                assertEquals(solved.subList(from, from + 9), stickers.subList(from, from + 9))
            }
        }
    }

    /** GH #556: the camera fails during the live scan: the card's button carries what Quick Scan had read. */
    @Test fun enterColorsOnTheCameraUnavailableCardAfterTheLiveScanReturnsWhatQuickScanRead() {
        quickScanActivity { scan, model ->
            showThreeFullyReadFaces()
            rule.runOnIdle { camera.fail() }
            settle(model)
            assertEquals(GuidedScanPhase.Unavailable, model.phase)
            rule.onNodeWithText("Enter colors instead").performClick()
            settle(model)
            val stickers = checkNotNull((outcome(scan.get()) as ScanOutcome.FellBackToEditor).stickers)
            assertTrue(stickers.count { it != null } > 27)
        }
    }

    /** GH #556: Close on that card asks before the mapped sides are dropped. */
    @Test fun closeOnTheCameraUnavailableCardAfterTheLiveScanAsksFirst() {
        quickScanActivity { scan, model ->
            showThreeFullyReadFaces()
            rule.runOnIdle { camera.fail() }
            settle(model)
            rule.onNodeWithTag("scanClose").performClick()
            settle(model)
            assertFalse(scan.get().isFinishing)
            rule.onNodeWithTag("scan:discard:confirm").performClick()
            settle(model)
            assertEquals(ScanOutcome.Cancelled, outcome(scan.get()))
        }
    }

    /** GH #556: the hand-over's faces are asked about too. */
    @Test fun backOnTheCameraUnavailableCardDuringAHandOverAsksFirst() {
        quickScanActivity { scan, model ->
            showThreeFullyReadFaces()
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            waitForCamera(continuous = false)
            rule.runOnIdle { camera.fail() }
            settle(model)
            rule.runOnIdle { scan.get().onBackPressedDispatcher.onBackPressed() }
            settle(model)
            assertFalse(scan.get().isFinishing)
            rule.onNodeWithTag("scan:discard").assertExists()
        }
    }

    @Test fun enterColorsInAnEmptyHandOverOpensABlankEditor() {
        quickScanActivity { scan, model ->
            show(emptyList())
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            rule.onNodeWithTag("scanEnterColors").performClick()
            settle(model)
            assertEquals(ScanOutcome.FellBackToEditor(null), outcome(scan.get()))
        }
    }

    @Test fun enterColorsInAnUnanchoredHandOverOpensABlankEditor() {
        quickScanActivity { scan, model ->
            show(listOf(Face.U), anchored = false)
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            rule.onNodeWithTag("scanEnterColors").performClick()
            settle(model)
            assertEquals(ScanOutcome.FellBackToEditor(null), outcome(scan.get()))
        }
    }

    @Test fun enterColorsInTheHandOverAfterAGuidedCaptureStillReturnsTheKeptFacesAndNeverAGuess() {
        val faces = listOf(Face.U, Face.F, Face.R)
        quickScanActivity { scan, model ->
            showThreeFullyReadFaces()
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            waitForCamera(continuous = false)
            camera.feed(ScanFrame(stats(Color.BLUE), 0))
            shutter(model)
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 2 of 3")
            rule.onNodeWithTag("scanEnterColors").performClick()
            settle(model)
            val stickers = checkNotNull((outcome(scan.get()) as ScanOutcome.FellBackToEditor).stickers)
            val solved = CubeState.SOLVED.toFacelets().colors
            // Every kept sticker is there, and whatever else is filled is what was scanned: nothing is guessed.
            faces.forEach { face ->
                assertEquals(
                    solved.subList(face.ordinal * 9, face.ordinal * 9 + 9),
                    stickers.subList(face.ordinal * 9, face.ordinal * 9 + 9),
                )
            }
            stickers.forEachIndexed { index, color -> if (color != null) assertEquals(solved[index], color) }
            assertEquals(Color.BLUE, stickers[Face.B.ordinal * 9 + 4])
            // GH #499: the faces neither kept nor captured come from Quick Scan; what it did not read stays blank.
            val read = threeFullyReadFacesHandoff().toFallbackStickers()
            listOf(Face.L, Face.D).forEach { face ->
                val from = face.ordinal * 9
                assertEquals(read.subList(from, from + 9), stickers.subList(from, from + 9))
                assertNull(stickers[from])
            }
        }
    }

    /** GH #499: *Scan face by face* on a reopened unavailable card, tapped before the calibration load has ended. */
    @Test fun scanFaceByFaceBeforeTheCalibrationHasLoadedStaysOnTheHandOver() = faceByFaceBeforeTheLoad(recreate = false)

    @Test fun scanFaceByFaceBeforeTheCalibrationHasLoadedStaysOnTheHandOverAcrossARecreation() = faceByFaceBeforeTheLoad(recreate = true)

    private fun faceByFaceBeforeTheLoad(recreate: Boolean) {
        unavailable = true
        val scan =
            Robolectric.buildActivity(
                GuidedScanActivity::class.java,
                launcher.quickScanIntent(RuntimeEnvironment.getApplication()),
            )
        scan.create()
        val model = ViewModelProvider(scan.get())[GuidedScanViewModel::class.java]
        val gate = java.util.concurrent.CountDownLatch(1)
        try {
            assertEquals(GuidedScanPhase.QuickScanUnavailable, model.phase)
            // The tap, with main held: its export is on the analyzer thread ahead of the load's last step, which the
            // gate then holds there.
            model.switchToFaceByFace()
            model.analyzerExecutor.submit {}.get()
            model.analyzerExecutor.submit { gate.await() }
            scan
                .start()
                .postCreate(null)
                .resume()
                .visible()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(!model.calibrationLoaded)
            assertHandOver(model)
            if (recreate) {
                scan.recreate()
                shadowOf(Looper.getMainLooper()).idle()
                assertTrue(!model.calibrationLoaded)
                assertHandOver(model)
            }
            gate.countDown()
            rule.awaitSynced { model.calibrationLoaded }
            settle(model)
            assertHandOver(model)
            waitForCamera(continuous = false)
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            assertEquals(GuidedScanPhase.QuickScanUnavailable, model.phase)
        } finally {
            gate.countDown()
            scan.pause().stop().destroy()
        }
    }

    private fun assertHandOver(model: GuidedScanViewModel) {
        val phase = model.phase
        assertTrue("$phase", phase is GuidedScanPhase.Viewfinder && phase.handOver)
    }

    /** GH #499: asked when main handles the frame, so a resize after its analysis began leaves the outlines alone. */
    @Test fun aFrameWhoseViewIsGoneWhenMainHandlesItKeepsTheOutlines() {
        quickScanActivity { _, model ->
            val handoff = testHandoff(listOf(Face.U, Face.R))
            val quad =
                ContinuousOverlayQuad(
                    Face.U,
                    Face.U,
                    listOf(Point2D(0.1, 0.1), Point2D(0.4, 0.1), Point2D(0.4, 0.4), Point2D(0.1, 0.4)),
                )
            var current = true

            fun frame(overlays: List<ContinuousOverlayQuad>) =
                ScanFrame(
                    stats(Color.WHITE),
                    0,
                    continuous = ContinuousFrame(testSnapshot(handoff), overlays),
                    viewCurrent = { current },
                )
            camera.feed(frame(listOf(quad)))
            settle(model)
            val outlines = model.continuous.outlines
            assertEquals(1, outlines.size)
            camera.feed(frame(emptyList())) { current = false }
            settle(model)
            assertEquals(outlines, model.continuous.outlines)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 2/6")
        }
    }

    @Test fun closingAnUnanchoredHandOverWithNoCaptureLeavesAtOnce() {
        quickScanActivity { scan, model ->
            show(listOf(Face.U), anchored = false)
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 1 of 6")
            rule.onNodeWithTag("scanClose").performClick()
            rule.waitForIdle()
            rule.onNodeWithTag("scan:discard").assertDoesNotExist()
            assertTrue(scan.get().isFinishing)
            assertEquals(ScanOutcome.Cancelled, outcome(scan.get()))
        }
    }

    @Test fun closingAnAnchoredCentresOnlyHandOverWithNoCaptureAsksFirst() {
        quickScanActivity { scan, model ->
            // Three sides mapped as the mapper exports them below six: no face is kept, yet Back would restore this map.
            show(listOf(Face.U, Face.F, Face.R), centresOnly = true)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 3/6")
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 1 of 6")
            rule.onNodeWithTag("scanClose").performClick()
            assertQuickScanDiscardCopy()
            assertTrue(!scan.get().isFinishing)
            // Cancel keeps the hand-over, and Back from it still returns to the map.
            rule.onNodeWithTag("scan:discard:cancel").performClick()
            rule.waitForIdle()
            rule.onNodeWithTag("scan:discard").assertDoesNotExist()
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 1 of 6")
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 3/6")
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            rule.onNodeWithTag("scanClose").performClick()
            rule.onNodeWithTag("scan:discard:confirm").performClick()
            assertEquals(ScanOutcome.Cancelled, outcome(scan.get()))
        }
    }

    @Test fun closingAnUnanchoredHandOverAfterACaptureAsksFirst() {
        quickScanActivity { scan, model ->
            show(listOf(Face.U), anchored = false)
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            waitForCamera(continuous = false)
            camera.feed(ScanFrame(stats(Color.GREEN), 0))
            shutter(model)
            rule.onNodeWithTag("scanProgress").assertTextEquals("Face 2 of 6")
            rule.onNodeWithTag("scanClose").performClick()
            assertQuickScanDiscardCopy()
            assertTrue(!scan.get().isFinishing)
            rule.onNodeWithTag("scan:discard:confirm").performClick()
            assertEquals(ScanOutcome.Cancelled, outcome(scan.get()))
        }
    }

    // Review and Correct (PO clarification Q8): six sides mapped, two conflicted stickers and four unread ones.

    /** Conflicted on R (review index 11) and F (index 21). */
    private val conflicted = listOf(FaceSlot(Face.F, 3), FaceSlot(Face.R, 2))

    /** Unread on U (indices 0 and 1), D (index 35) and B (index 52). */
    private val unread = setOf(FaceSlot(Face.U, 0), FaceSlot(Face.U, 1), FaceSlot(Face.D, 8), FaceSlot(Face.B, 7))
    private val earlyBlanks = listOf(0, 1, 11, 21, 35, 52)

    /** The cue names the face of the first conflicted slot in sorted order (R), as the mapper does. */
    private fun showStalled(cue: ContinuousScanCue = ContinuousScanCue.ResolveConflict(Face.R)) =
        show(Face.entries, cue, blanks = conflicted.toSet() + unread, conflicts = conflicted)

    /** Taps *Review and Correct* and returns the early review it opened. */
    private fun openEarlyReview(model: GuidedScanViewModel): GuidedScanPhase.Review {
        rule.onNodeWithTag("quickScan:reviewAndCorrect").assertIsDisplayed().performClick()
        settle(model)
        if (rule.onAllNodesWithTag("review:coach").fetchSemanticsNodes().isNotEmpty()) rule.onNodeWithTag("review:coach").performClick()
        return model.phase as GuidedScanPhase.Review
    }

    private fun earlyReview(model: GuidedScanViewModel) = model.phase as GuidedScanPhase.Review

    /** Taps [color], then waits out a face transition the paint may have started (GH #546): taps are ignored meanwhile. */
    private fun paint(color: Color) {
        rule.onNodeWithTag("swatch:${color.name}").performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(FACE_HOLD_MS + FACE_FADE_MS + FACE_MARGIN_MS)
        rule.waitForIdle()
    }

    @Test fun reviewAndCorrectOpensTheReviewWithTheConflictedStickersFirstAndAcceptFinishesTheScan() {
        camera.flash = true
        quickScanActivity { scan, model ->
            showStalled()
            rule.onNodeWithTag("quickScan:torch").assert(hasText("Torch off")).performClick()
            settle(model)
            assertEquals(true, camera.torchCalls.last())
            assertTrue(camera.analyzing())
            val opened = openEarlyReview(model)
            // The fresh export: confirmed stickers as read, the two conflicted and four unread ones blank, none guessed.
            assertTrue(opened.early)
            assertEquals(earlyBlanks, opened.review.blanks)
            val solved = CubeState.SOLVED.toFacelets().colors
            opened.review.stickers.forEachIndexed { index, color -> if (color != null) assertEquals(solved[index], color) }
            // The first conflicted sticker is selected, although two unread blanks come before it in sticker order.
            assertEquals(11, opened.review.selected)
            // The torch is off, the camera has stopped and no frame is analysed while the review is open.
            assertEquals(false, model.torchOn)
            assertEquals(false, camera.torchCalls.last())
            assertEquals(null, camera.receiver)
            assertTrue(!camera.analyzing())
            rule.onNodeWithTag("review:accept").performScrollTo().assertIsNotEnabled()
            // Setting a colour goes to the other conflicted sticker, then to the unread ones in the usual order.
            paint(Color.RED)
            assertEquals(21, earlyReview(model).review.selected)
            paint(Color.GREEN)
            assertEquals(35, earlyReview(model).review.selected)
            paint(Color.YELLOW)
            assertEquals(52, earlyReview(model).review.selected)
            paint(Color.BLUE)
            assertEquals(0, earlyReview(model).review.selected)
            paint(Color.WHITE)
            assertEquals(1, earlyReview(model).review.selected)
            paint(Color.WHITE)
            assertTrue(earlyReview(model).early)
            rule.onNodeWithTag("review:accept").performScrollTo().performClick()
            assertEquals(ScanOutcome.Accepted(CubeState.SOLVED), outcome(scan.get()))
            val run = quickScanRuns().single()
            assertTrue(run, " fallbackFaces=0 " in "$run " && " outcome=ACCEPTED " in "$run ")
            // The run line tells a scan finished by hand in an early review from one the camera finished.
            assertTrue(run, " earlyReview=1 " in "$run ")
            // On that line each blank filled by hand counts as a correction, like a sticker changed by hand.
            assertTrue(run, " corrections=6 " in "$run ")
        }
    }

    @Test fun backFromACalibrationOpenedInTheEarlyReviewReturnsToItAndThenToTheLiveScanWithTheTorchOff() {
        camera.flash = true
        quickScanActivity { scan, model ->
            showStalled()
            val opened = openEarlyReview(model)
            rule.runOnIdle { model.phase = opened.copy(offerCalibration = true) }
            val offered = earlyReview(model)
            rule.onNodeWithTag("review:calibrate:offer").performScrollTo().performClick()
            rule.onNodeWithTag("review:calibrate:confirm").performClick()
            settle(model)
            // A calibration opened from the review starts with the torch off (PO decision 2026-12-05); the Learner lights it.
            assertTrue(model.phase is GuidedScanPhase.Calibration)
            assertEquals(false, model.torchOn)
            waitForCamera(continuous = false)
            camera.feed(ScanFrame(stats(Color.WHITE), 0))
            settle(model)
            rule.onNodeWithTag("quickScan:torch").assert(hasText("Torch off")).performClick()
            settle(model)
            assertEquals(true, camera.torchCalls.last())
            // Back leaves the calibration for the same early review.
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            assertTrue(model.phase === offered)
            assertTrue(earlyReview(model).early)
            rule.onNodeWithTag("review:accept").assertExists()
            // Back again returns to the live scan, and turns off the torch the calibration had lit.
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            assertTrue(!scan.get().isFinishing)
            assertEquals(GuidedScanPhase.Continuous, model.phase)
            assertEquals(false, model.torchOn)
            waitForCamera(continuous = true)
            settle(model)
            assertEquals(false, camera.torchCalls.last())
            rule.onNodeWithTag("quickScan:torch").assert(hasText("Torch off"))
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 6/6")
        }
    }

    @Test fun enterColorsInACalibrationOpenedFromTheEarlyReviewStillMarksTheRunAsAnEarlyReview() {
        quickScanActivity { scan, model ->
            showStalled()
            val opened = openEarlyReview(model)
            rule.runOnIdle { model.phase = opened.copy(offerCalibration = true) }
            rule.onNodeWithTag("review:calibrate:offer").performScrollTo().performClick()
            rule.onNodeWithTag("review:calibrate:confirm").performClick()
            settle(model)
            assertTrue(model.phase is GuidedScanPhase.Calibration)
            // The scan ends from the calibration, not from the review itself: the run line still carries the mark.
            rule.onNodeWithTag("scanEnterColors").performClick()
            assertEquals(ScanOutcome.FellBackToEditor(opened.review.stickers), outcome(scan.get()))
            val run = quickScanRuns().single()
            assertTrue(run, " outcome=FELL_BACK_TO_EDITOR " in "$run " && " earlyReview=1 " in "$run ")
        }
    }

    @Test fun enterColorsInTheEarlyReviewKeepsItsStickersForTheEditorAndAsksNothing() {
        quickScanActivity { scan, model ->
            showStalled()
            openEarlyReview(model)
            paint(Color.RED)
            val stickers = earlyReview(model).review.stickers
            assertEquals(Color.RED, stickers[11])
            assertEquals(earlyBlanks - 11, earlyReview(model).review.blanks)
            rule.onNodeWithTag("review:enterColors").performScrollTo().performClick()
            rule.onNodeWithTag("review:discard").assertDoesNotExist()
            assertEquals(ScanOutcome.FellBackToEditor(stickers), outcome(scan.get()))
            val run = quickScanRuns().single()
            assertTrue(run, " outcome=FELL_BACK_TO_EDITOR " in "$run " && " earlyReview=1 " in "$run ")
        }
    }

    @Test fun aRotationKeepsTheEarlyReviewWithItsColoursAndBackStillReturnsToTheLiveScan() {
        quickScanActivity { scan, model ->
            showStalled()
            val before = model.continuous
            openEarlyReview(model)
            paint(Color.RED)
            scan.recreate()
            settle(model)
            assertTrue(ViewModelProvider(scan.get())[GuidedScanViewModel::class.java] === model)
            val after = earlyReview(model)
            assertTrue(after.early)
            assertEquals(Color.RED, after.review.stickers[11])
            assertEquals(earlyBlanks - 11, after.review.blanks)
            assertEquals(21, after.review.selected)
            rule.onNodeWithTag("review:accept").assertExists()
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            rule.onNodeWithTag("review:discard").assertDoesNotExist()
            assertTrue(!scan.get().isFinishing)
            assertEquals(GuidedScanPhase.Continuous, model.phase)
            assertTrue(model.continuous === before)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 6/6")
            rule.onNodeWithTag("quickScan:cue").assertTextEquals("Show the red face clearly to resolve a conflict.")
            assertEquals(1, enginesCreated)
            assertEquals(0, engineResets)
        }
    }

    @Test fun theEarlyReviewCorrectsWronglyReadStickersAndAcceptFinishesTheScan() {
        quickScanActivity { scan, model ->
            // All 54 stickers are set, but U1 and R1 were read as each other's colour: no blank, and no valid cube.
            val full = testHandoff(Face.entries)

            fun misread(
                face: Face,
                color: Color,
            ) = full.faces.getValue(face).let { it.copy(colors = it.colors.mapIndexed { cell, read -> if (cell == 0) color else read }) }
            val wrong = full.copy(faces = full.faces + (Face.U to misread(Face.U, Color.RED)) + (Face.R to misread(Face.R, Color.WHITE)))
            exported = ContinuousScanExport.Partial(wrong)
            camera.feed(
                ScanFrame(
                    stats(Color.WHITE),
                    0,
                    continuous = ContinuousFrame(testSnapshot(wrong, ContinuousScanCue.KeepTurningRealign), emptyList()),
                ),
            )
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 6/6")
            val opened = openEarlyReview(model)
            assertTrue(opened.early)
            assertTrue(opened.review.blanks.isEmpty())
            assertEquals(Color.RED to Color.WHITE, opened.review.stickers[0] to opened.review.stickers[9])
            rule.onNodeWithTag("review:accept").performScrollTo().assertIsNotEnabled()
            // The Learner picks each wrong sticker (the first of its face) and sets its colour. A face tab selects a
            // conflicting sticker of that face (GH #545): U's first is U9, which repeats R1's white.
            rule.onNodeWithTag("editor:face:${Face.U.ordinal}").performScrollTo().performClick()
            assertEquals(8, earlyReview(model).review.selected)
            rule.onNodeWithTag("sticker:0").performScrollTo().performClick()
            assertEquals(0, earlyReview(model).review.selected)
            paint(Color.WHITE)
            rule.onNodeWithTag("review:accept").performScrollTo().assertIsNotEnabled()
            rule.onNodeWithTag("editor:face:${Face.R.ordinal}").performScrollTo().performClick()
            assertEquals(9, earlyReview(model).review.selected)
            paint(Color.RED)
            assertEquals(CubeState.SOLVED.toFacelets().colors, earlyReview(model).review.stickers)
            rule.onNodeWithTag("review:accept").performScrollTo().performClick()
            assertEquals(ScanOutcome.Accepted(CubeState.SOLVED), outcome(scan.get()))
            val run = quickScanRuns().single()
            assertTrue(run, " corrections=2 " in "$run " && " outcome=ACCEPTED " in "$run " && " earlyReview=1 " in "$run ")
        }
    }

    @Test fun backFromTheEarlyReviewReturnsToTheLiveScanAsItWasAndDropsItsColours() {
        camera.flash = true
        quickScanActivity { scan, model ->
            showStalled()
            rule.onNodeWithTag("quickScan:torch").performClick()
            settle(model)
            val before = model.continuous
            openEarlyReview(model)
            paint(Color.RED)
            paint(Color.GREEN)
            assertEquals(listOf(0, 1, 35, 52), earlyReview(model).review.blanks)
            // Back asks nothing, although the review was changed.
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            rule.onNodeWithTag("review:discard").assertDoesNotExist()
            rule.onNodeWithTag("scan:discard").assertDoesNotExist()
            assertTrue(!scan.get().isFinishing)
            assertEquals(GuidedScanPhase.Continuous, model.phase)
            // The camera-built map, the count and the cue are the ones shown before the tap; the engine was not touched.
            assertTrue(model.continuous === before)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 6/6")
            rule.onNodeWithTag("quickScan:cue").assertTextEquals("Show the red face clearly to resolve a conflict.")
            assertEquals(0, engineResets)
            assertEquals(1, enginesCreated)
            // The torch stays off.
            rule.onNodeWithTag("quickScan:torch").assert(hasText("Torch off"))
            assertEquals(false, model.torchOn)
            waitForCamera(continuous = true)
            assertEquals(false, camera.torchCalls.last())
            assertTrue(!model.analysisHeld && !model.busy && camera.analyzing())
            // Opening it again shows the camera-built map without the colours set before.
            val again = openEarlyReview(model)
            assertEquals(earlyBlanks, again.review.blanks)
            assertEquals(11, again.review.selected)
            assertTrue(again.corrections.isEmpty() && !again.edited)
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            // Scanning goes on: the next frame is analysed and shown.
            waitForCamera(continuous = true)
            show(Face.entries.take(5))
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 5/6")
        }
    }

    @Test fun aRetakeFinishedInTheEarlyReviewIsDroppedOnBack() {
        quickScanActivity { scan, model ->
            showStalled()
            val opened = openEarlyReview(model)
            // Back keeps its nearer meanings first: it leaves retake mode, then a retake viewfinder, for this review.
            rule.onNodeWithTag("review:retakeFaces").performScrollTo().performClick()
            rule.onNodeWithTag("review:retake:start").assertExists()
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            rule.onNodeWithTag("review:retake:start").assertDoesNotExist()
            assertTrue(model.phase === opened)

            fun startRetakeOfGreen() {
                rule.onNodeWithTag("review:retakeFaces").performScrollTo().performClick()
                rule.onNodeWithTag("reviewNet:face:${Face.F.ordinal}").performClick()
                rule.onNodeWithTag("review:retake:start").performScrollTo().performClick()
                rule.awaitSynced {
                    (model.phase as? GuidedScanPhase.Viewfinder)?.fromReview != null
                }
                waitForCamera(continuous = false)
            }
            startRetakeOfGreen()
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            assertTrue(model.phase === opened)
            // A finished retake of the green face fills its conflicted sticker; the review is still the early one.
            startRetakeOfGreen()
            camera.feed(ScanFrame(stats(Color.GREEN), 0))
            shutter(model)
            rule.awaitSynced {
                model.phase is GuidedScanPhase.Review
            }
            val retaken = earlyReview(model)
            assertTrue(retaken.early)
            assertEquals(earlyBlanks - 21, retaken.review.blanks)
            assertEquals(Color.GREEN, retaken.review.stickers[21])
            assertEquals(11, retaken.review.selected)
            // The early review is read with the hand-off's own centres, so one retaken face does not bring up the calibration offer.
            assertEquals(opened.calibration, retaken.calibration)
            assertTrue(retaken.calibration != null)
            assertTrue(!retaken.offerCalibration)
            rule.onNodeWithTag("review:calibrate:offer").assertDoesNotExist()
            // Back drops the retake with the rest of the review.
            rule.onNodeWithTag("review:accept").assertExists()
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            assertTrue(!scan.get().isFinishing)
            assertEquals(GuidedScanPhase.Continuous, model.phase)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 6/6")
            waitForCamera(continuous = true)
            val again = openEarlyReview(model)
            assertEquals(earlyBlanks, again.review.blanks)
            assertEquals(null, again.review.stickers[21])
            assertTrue(again.samples.isEmpty())
        }
    }

    @Test fun backReturnsToTheLiveScanEvenBeforeTheEarlyReviewIsDrawn() {
        quickScanActivity { scan, model ->
            showStalled()
            val before = model.continuous
            // The phase is the early review, but its screen is not composed yet: Back is then the activity's own.
            rule.runOnIdle {
                model.phase =
                    GuidedScanPhase.Review(
                        dev.cubentia.domain.recognition.ScanReview
                            .from(exported.handoff),
                        early = true,
                    )
                scan.get().onBackPressedDispatcher.onBackPressed()
            }
            settle(model)
            assertTrue(!scan.get().isFinishing)
            assertEquals(GuidedScanPhase.Continuous, model.phase)
            assertTrue(model.continuous === before)
        }
    }

    @Test fun closeInTheEarlyReviewAlwaysAsksAndDiscardCancelsTheScan() {
        quickScanActivity { scan, model ->
            showStalled()
            openEarlyReview(model)
            // Nothing was changed, and Close still asks "Discard this scan?".
            rule.onNodeWithTag("review:close").performScrollTo().performClick()
            rule.onNodeWithTag("review:discard").assertIsDisplayed()
            rule.onNodeWithText("Discard this scan?").assertIsDisplayed()
            assertTrue(!scan.get().isFinishing)
            rule.onNodeWithTag("review:discard:cancel").performClick()
            rule.onNodeWithTag("review:discard").assertDoesNotExist()
            // Cancel stays in the review with its work.
            paint(Color.RED)
            rule.onNodeWithTag("review:close").performScrollTo().performClick()
            rule.onNodeWithTag("review:discard:cancel").performClick()
            assertTrue(!scan.get().isFinishing)
            assertEquals(Color.RED, earlyReview(model).review.stickers[11])
            assertTrue(earlyReview(model).early)
            rule.onNodeWithTag("review:close").performScrollTo().performClick()
            rule.onNodeWithTag("review:discard:confirm").performClick()
            assertEquals(ScanOutcome.Cancelled, outcome(scan.get()))
        }
    }

    @Test fun underALatchedTwistReviewAndCorrectStaysAndBackReturnsToTheWaitingScan() {
        quickScanActivity { scan, model ->
            showStalled(ContinuousScanCue.LayerTwistDetected)
            exported = ContinuousScanExport.TwistDetected(1, exported.handoff)
            assertTrue(model.analysisHeld)
            val opened = openEarlyReview(model)
            assertTrue(opened.early)
            assertEquals(earlyBlanks, opened.review.blanks)
            assertEquals(11, opened.review.selected)
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            // The twist is still latched: the kept net and count, the twist cue, and no frame analysed until Reset.
            assertEquals(GuidedScanPhase.Continuous, model.phase)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 6/6")
            rule.onNodeWithTag("quickScan:cue").assertTextEquals("A layer turned during the scan. Hold the layers steady and scan again.")
            rule.onNodeWithTag("quickScan:reviewAndCorrect").assertIsDisplayed()
            waitForCamera(continuous = true)
            assertTrue(model.analysisHeld && !camera.analyzing())
            assertEquals(0, engineResets)
            rule.onNodeWithTag("quickScan:reset").performClick()
            settle(model)
            assertEquals(1, engineResets)
            assertTrue(!model.analysisHeld && camera.analyzing())
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 0/6")
            rule.onNodeWithTag("quickScan:reviewAndCorrect").assertDoesNotExist()
        }
    }

    @Test fun reviewAndCorrectIsNotOfferedBelowItsLimitsOrDuringTheCompletionHold() {
        quickScanActivity { _, model ->
            rule.onNodeWithTag("quickScan:reviewAndCorrect").assertDoesNotExist()
            show(Face.entries.take(3))
            rule.onNodeWithTag("quickScan:reviewAndCorrect").assertDoesNotExist()
            show(Face.entries.take(4))
            rule.onNodeWithTag("quickScan:reviewAndCorrect").assertIsDisplayed()
            show(Face.entries.take(3))
            rule.onNodeWithTag("quickScan:reviewAndCorrect").assertDoesNotExist()
            // A call that arrives with the action hidden opens nothing.
            rule.runOnIdle { model.reviewAndCorrect() }
            settle(model)
            assertEquals(GuidedScanPhase.Continuous, model.phase)
            // The completion hold: Review opens by itself, as the completed scan's review.
            show(Face.entries, ContinuousScanCue.AllVerified)
            rule.onNodeWithTag("quickScan:cue").assertTextEquals("All 54 stickers verified.")
            rule.onNodeWithTag("quickScan:reviewAndCorrect").assertDoesNotExist()
            advanceHold(model)
            assertTrue(!earlyReview(model).early)
        }
    }

    @Test fun anExportThatIsAlreadyCompleteOpensTheCompletedScansReview() {
        quickScanActivity { scan, model ->
            showStalled()
            // The mapper finished between the shown frame and the tap: the fresh export is the completed scan.
            val full = testHandoff(Face.entries)
            exported = ContinuousScanExport.Complete(CubeState.SOLVED, CubeState.SOLVED.toFacelets(), full)
            val opened = openEarlyReview(model)
            assertTrue(!opened.early)
            assertTrue(opened.review.blanks.isEmpty() && opened.review.checkFirst.isEmpty())
            // The completed review's own rule: Close with no change asks nothing and keeps the scan for the Editor.
            rule.onNodeWithTag("review:close").performScrollTo().performClick()
            rule.onNodeWithTag("review:discard").assertDoesNotExist()
            assertEquals(ScanOutcome.FellBackToEditor(full.toFallbackStickers()), outcome(scan.get()))
        }
    }

    // ---- Story 10.34: the debug Quick Scan session recording, through the real activity and view model ----

    private fun session(model: GuidedScanViewModel) = model.session as QuickScanSessionController

    /** Lets the session's io thread, the analyzer thread and the main looper run until [done]. */
    private fun awaitSession(
        model: GuidedScanViewModel,
        done: () -> Boolean,
    ) = rule.awaitSynced {
        settle(model)
        done()
    }

    private fun rec(model: GuidedScanViewModel) {
        rule.onNodeWithTag("quickScan:rec").assertTextEquals("Rec").performClick()
        awaitSession(model) { session(model).phase is SessionPhase.Recording }
    }

    @Test fun recClearsTheMapAndNoFrameIsAnalysedWhileTheSessionSheetIsOpen() {
        quickScanActivity { _, model ->
            show(listOf(Face.U, Face.R))
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 2/6")
            val resets = engineResets
            rec(model)
            // Answer 3: Rec clears the map and the engine records from frame 0.
            assertTrue(engineResets > resets)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 0/6")
            rule.onNodeWithTag("quickScan:recIndicator").assertExists()
            show(listOf(Face.U))
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 1/6")
            rule.onNodeWithTag("quickScan:rec").assertTextEquals("Stop").performClick()
            awaitSession(model) { session(model).phase is SessionPhase.Stopped }
            rule.onNodeWithTag("quickScan:sessionSheet").assertExists()
            assertTrue(!camera.analyzing())
            show(listOf(Face.U, Face.R, Face.F))
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 1/6")
            rule.onNodeWithTag("session:discard").performScrollTo().performClick()
            rule.onNodeWithTag("session:discard:confirm").performClick()
            awaitSession(model) { session(model).phase == SessionPhase.Idle }
            assertTrue(camera.analyzing())
            show(listOf(Face.U, Face.R, Face.F))
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 3/6")
        }
    }

    /** GH #497: the camera reads no frame once a cap ended the capture, before the overlay's tick has seen it. */
    @Test fun aCaptureThatEndedByItselfStopsTheCameraBeforeTheSheetOpens() {
        quickScanActivity { _, model ->
            rec(model)
            val capture = (session(model).phase as SessionPhase.Recording).capture
            rule.runOnUiThread {
                capture.stop(dev.cubentia.domain.recognition.continuous.session.SessionStopReason.FRAME_CAP)
                assertTrue(session(model).phase is SessionPhase.Recording)
                assertTrue(!camera.analyzing())
                // The frame that ended the capture is still delivered to the screen.
                assertTrue(!session(model).holdsAnalysis)
            }
            awaitSession(model) { session(model).phase is SessionPhase.Stopped }
            assertTrue(!camera.analyzing())
        }
    }

    @Test fun completionWhileRecordingOpensTheSheetAndScanReviewWaitsForSaveAndDismiss() {
        quickScanActivity { _, model ->
            rec(model)
            show(Face.entries, ContinuousScanCue.AllVerified)
            advanceHold(model)
            awaitSession(model) { session(model).phase is SessionPhase.Stopped }
            assertEquals(
                dev.cubentia.domain.recognition.continuous.session.SessionStopReason.COMPLETE,
                (session(model).phase as SessionPhase.Stopped).reason,
            )
            rule.onNodeWithTag("review:retakeFaces").assertDoesNotExist()
            rule.onNodeWithTag("session:save").performScrollTo().performClick()
            awaitSession(model) { session(model).notice != null }
            advanceHold(model)
            // Answer 13: the hand-off waits for the notice.
            rule.onNodeWithTag("review:retakeFaces").assertDoesNotExist()
            assertEquals(GuidedScanPhase.Continuous, model.phase)
            rule.onNodeWithTag("session:dismiss").performClick()
            advanceHold(model)
            rule.onNodeWithTag("review:retakeFaces").assertExists()
        }
    }

    @Test fun closeAndTheBackgroundStopARecordingAndTheSheetComesBack() {
        quickScanActivity { scan, model ->
            rec(model)
            show(listOf(Face.U))
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            // Stopped first; the sheet waits behind the screen's own "Discard this scan?".
            assertTrue(session(model).phase is SessionPhase.Stopped)
            rule.onNodeWithTag("scan:discard:cancel").assertExists()
            rule.onNodeWithTag("quickScan:sessionSheet").assertDoesNotExist()
            rule.onNodeWithTag("scan:discard:cancel").performClick()
            settle(model)
            rule.onNodeWithTag("quickScan:sessionSheet").assertExists()
            rule.onNodeWithTag("session:save").performScrollTo().performClick()
            awaitSession(model) { session(model).notice != null }
            rec(model)
            scan.pause().stop()
            val stopped = session(model).phase as SessionPhase.Stopped
            assertEquals(dev.cubentia.domain.recognition.continuous.session.SessionStopReason.OPERATOR, stopped.reason)
            scan.start().resume()
            settle(model)
            rule.onNodeWithTag("quickScan:sessionSheet").assertExists()
        }
    }

    /** Story 10.40 part B: the screen is the free-order one, with nothing seen, as [phase] of a recording begins. */
    private fun assertAnEmptyFreeOrderScan() {
        rule.onNodeWithTag("quickScan:tiles").assertExists()
        rule.onNodeWithTag("quickScan:net").assertDoesNotExist()
        rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 0/6")
        rule.onNodeWithTag("quickScan:reviewAndCorrect").assertDoesNotExist()
    }

    /** Story 10.40 part B: Rec starts a new scan, which stays a free-order one before its first frame arrives. */
    @Test fun recOnAFreeOrderScanKeepsTheFreeOrderScreenAndRecordsAFreeOrderSession() {
        freeOrderReader = true
        quickScanActivity { _, model ->
            settle(model)
            showFree(2)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 2/6")
            rec(model)
            assertTrue(model.continuous.freeOrder)
            assertAnEmptyFreeOrderScan()
            rule.onNodeWithTag("quickScan:recIndicator").assertExists()
            // The session knows its reader from the screen.
            assertTrue(model.freeOrderReader)
            showFree(1)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 1/6")
        }
    }

    /** Story 10.40 part B: the baseline run's fresh scan is a free-order one too, and so is the scan that comes back. */
    @Test fun aBaselineRunOnAFreeOrderScanKeepsTheFreeOrderScreen() {
        freeOrderReader = true
        quickScanActivity { _, model ->
            settle(model)
            rec(model)
            showFree(2)
            rule.onNodeWithTag("quickScan:rec").performClick()
            awaitSession(model) { session(model).phase is SessionPhase.Stopped }
            rule.onNodeWithText("Run baseline (30 s)").performScrollTo().performClick()
            awaitSession(model) { session(model).phase is SessionPhase.Baseline }
            assertTrue(model.continuous.freeOrder)
            assertAnEmptyFreeOrderScan()
            showFree(1)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 1/6")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31))
            rule.runOnIdle { session(model).tick() }
            awaitSession(model) { session(model).phase is SessionPhase.Stopped }
            assertTrue(model.continuous.freeOrder)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 2/6")
        }
    }

    /** Story 10.40 part B: a calibration saved from the review restarts the scan, which stays a free-order one. */
    @Test fun aCalibrationSavedFromTheReviewRestartsAFreeOrderScanAsAFreeOrderScan() {
        freeOrderReader = true
        quickScanActivity { _, model ->
            settle(model)
            showFree(6, accepted = CubeState.SOLVED)
            advanceHold(model)
            if (rule.onAllNodesWithTag("review:coach").fetchSemanticsNodes().isNotEmpty()) rule.onNodeWithTag("review:coach").performClick()
            assertTrue(model.phase is GuidedScanPhase.Review)
            calibrateFromTheReview(model)
            assertEquals(GuidedScanPhase.Continuous, model.phase)
            assertTrue(model.continuous.freeOrder)
            assertAnEmptyFreeOrderScan()
            showFree(3)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 3/6")
        }
    }

    @Test fun aBaselineRunFeedsAFreshEngineAndThenRestoresTheEarlierMap() {
        quickScanActivity { _, model ->
            rec(model)
            show(listOf(Face.U, Face.R))
            rule.onNodeWithTag("quickScan:rec").performClick()
            awaitSession(model) { session(model).phase is SessionPhase.Stopped }
            val pending = model.engine
            val created = enginesCreated
            rule.onNodeWithText("Run baseline (30 s)").performScrollTo().performClick()
            awaitSession(model) { session(model).phase is SessionPhase.Baseline }
            assertEquals(created + 1, enginesCreated)
            assertTrue(model.engine !== pending)
            // The camera is rebound to the fresh engine, so the baseline tap sees the real frames.
            assertTrue(camera.engine === model.engine)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 0/6")
            rule.onNodeWithTag("quickScan:reset").assertIsNotEnabled()
            show(listOf(Face.U))
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 1/6")
            // The fresh engine's frames are timed by the baseline tap.
            repeat(5) { i ->
                model.analyzerExecutor
                    .submit { checkNotNull(model.engine).frameDone(i * 33_000_000L, 20_000_000L, 90, 640, 480, 0, 0, 640, 480) }
                    .get()
            }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31))
            rule.runOnIdle { session(model).tick() }
            awaitSession(model) { session(model).phase is SessionPhase.Stopped }
            assertTrue(model.engine === pending)
            assertTrue(camera.engine === pending)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 2/6")
            rule.onNodeWithText("Baseline p50 20.0 ms").assertExists()
        }
    }

    /** Rec, two sides, Stop, then Run baseline: the baseline run is live with a fresh engine; the kept engine and map. */
    private fun startBaselineRun(model: GuidedScanViewModel): Pair<ContinuousScanEngine?, Any> {
        rec(model)
        show(listOf(Face.U, Face.R))
        rule.onNodeWithTag("quickScan:rec").performClick()
        awaitSession(model) { session(model).phase is SessionPhase.Stopped }
        val pending = model.engine
        val kept = model.continuous
        rule.onNodeWithText("Run baseline (30 s)").performScrollTo().performClick()
        awaitSession(model) { session(model).phase is SessionPhase.Baseline }
        return pending to kept
    }

    @Test fun aTwistOrACompletionDuringTheBaselineRunNeverHoldsItsAnalysis() {
        quickScanActivity { _, model ->
            startBaselineRun(model)
            show(Face.entries, ContinuousScanCue.AllVerified)
            assertTrue(!model.analysisHeld)
            assertTrue(camera.analyzing())
            show(listOf(Face.U, Face.F, Face.R), ContinuousScanCue.LayerTwistDetected)
            assertTrue(!model.analysisHeld)
            assertTrue(camera.analyzing())
            advanceHold(model)
            assertTrue(session(model).phase is SessionPhase.Baseline)
            assertEquals(GuidedScanPhase.Continuous, model.phase)
        }
    }

    @Test fun aDetectorFailureDuringTheBaselineRunBringsTheKeptEngineAndMapBackBehindTheCard() {
        quickScanActivity { _, model ->
            val (pending, kept) = startBaselineRun(model)
            assertTrue(model.continuous !== kept)
            show(listOf(Face.U))
            feedUnavailable()
            settle(model)
            waitForUnavailableCard()
            assertTrue(model.engine === pending)
            assertTrue(model.continuous === kept)
            assertEquals(SessionPhase.Idle, session(model).phase)
        }
    }

    @Test fun resetWhileRecordingStopsAndTheMapIsClearedOnlyAfterDiscard() {
        quickScanActivity { _, model ->
            rec(model)
            show(listOf(Face.U, Face.R))
            rule.onNodeWithTag("quickScan:reset").performClick()
            awaitSession(model) { session(model).phase is SessionPhase.Stopped }
            assertEquals(
                dev.cubentia.domain.recognition.continuous.session.SessionStopReason.RESET,
                (session(model).phase as SessionPhase.Stopped).reason,
            )
            rule.onNodeWithTag("quickScan:sessionSheet").assertExists()
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 2/6")
            rule.onNodeWithTag("session:discard").performScrollTo().performClick()
            rule.onNodeWithTag("session:discard:confirm").performClick()
            awaitSession(model) { session(model).phase == SessionPhase.Idle }
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 0/6")
        }
    }

    @Test fun scanFaceByFaceWhileRecordingStopsItAndBackReturnsToTheSheet() {
        quickScanActivity { scan, model ->
            rec(model)
            show(listOf(Face.U), anchored = false)
            rule.onNodeWithTag("quickScan:faceByFace").performClick()
            settle(model)
            assertTrue(session(model).phase is SessionPhase.Stopped)
            rule.onNodeWithTag("scanProgress").assertExists()
            rule.onNodeWithTag("quickScan:sessionSheet").assertDoesNotExist()
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            waitForCamera(continuous = true)
            rule.onNodeWithTag("quickScan:sessionSheet").assertExists()
        }
    }

    @Test fun aRotationKeepsARecordingRunning() {
        quickScanActivity { scan, model ->
            rec(model)
            show(listOf(Face.U))
            val engine = model.engine
            scan.recreate()
            waitForCamera(continuous = true)
            settle(model)
            assertTrue(ViewModelProvider(scan.get())[GuidedScanViewModel::class.java] === model)
            assertTrue(session(model).phase is SessionPhase.Recording)
            assertTrue(camera.engine === engine)
            rule.onNodeWithTag("quickScan:recIndicator").assertExists()
        }
    }

    @Test fun resetOnASavedCompletedScansNoticeLetsTheLiveScanRunAgain() {
        quickScanActivity { _, model ->
            rec(model)
            show(Face.entries, ContinuousScanCue.AllVerified)
            advanceHold(model)
            awaitSession(model) { session(model).phase is SessionPhase.Stopped }
            rule.onNodeWithTag("session:save").performScrollTo().performClick()
            awaitSession(model) { session(model).notice != null }
            rule.onNodeWithTag("quickScan:reset").performClick()
            settle(model)
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 0/6")
            assertTrue(camera.analyzing())
            show(listOf(Face.U))
            rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 1/6")
            rule.onNodeWithTag("quickScan:rec").assertTextEquals("Rec")
        }
    }

    @Test fun aCancelledDiscardOnASavedCompletedScansNoticeKeepsScanReviewWaiting() {
        quickScanActivity { scan, model ->
            rec(model)
            show(Face.entries, ContinuousScanCue.AllVerified)
            advanceHold(model)
            awaitSession(model) { session(model).phase is SessionPhase.Stopped }
            rule.onNodeWithTag("session:save").performScrollTo().performClick()
            awaitSession(model) { session(model).notice != null }
            scan.get().onBackPressedDispatcher.onBackPressed()
            settle(model)
            rule.onNodeWithTag("scan:discard:cancel").performClick()
            advanceHold(model)
            // Answer 13: Scan Review still waits for the notice.
            rule.onNodeWithTag("review:retakeFaces").assertDoesNotExist()
            assertEquals(GuidedScanPhase.Continuous, model.phase)
            rule.onNodeWithTag("session:dismiss").performClick()
            advanceHold(model)
            rule.onNodeWithTag("review:retakeFaces").assertExists()
        }
    }

    /**
     * Opens Quick Scan from the Solve tab (`solve:quickScan`) and runs [body] on its activity once it is [ready]: by
     * default once the continuous camera runs (the detector-unavailable card, GH #390, never starts it and waits for the
     * card instead).
     */
    private fun quickScanActivity(
        ready: () -> Unit = { waitForCamera(continuous = true) },
        body: (org.robolectric.android.controller.ActivityController<GuidedScanActivity>, GuidedScanViewModel) -> Unit,
    ) {
        val main = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            rule.awaitSynced { rule.onAllNodesWithTag("welcome:imNew").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("welcome:imNew").performClick()
            rule.onNodeWithTag("nav:solve").performClick()
            rule.onNodeWithTag("solve:quickScan").assertContentDescriptionEquals("Quick Scan, BETA").performClick()
            val shadow = shadowOf(main.get())
            rule.awaitSynced {
                shadow.peekNextStartedActivityForResult() != null
            }
            val intent = shadow.nextStartedActivityForResult.intent
            val scan = setupScan(intent)
            try {
                ready()
                body(scan, ViewModelProvider(scan.get())[GuidedScanViewModel::class.java])
                if (scan.get().isFinishing) {
                    val result = shadowOf(scan.get())
                    shadow.receiveResult(intent, result.resultCode, result.resultIntent)
                    rule.waitForIdle()
                    val flow = ViewModelProvider(main.get())[SolveFlowViewModel::class.java]
                    when (val decoded = ScanFlowContract.decode(result.resultCode, result.resultIntent)) {
                        is ScanOutcome.Accepted -> {
                            if (decoded.state == CubeState.SOLVED) {
                                assertEquals(SolvePhase.AlreadySolved, flow.phase.value)
                                rule.onNodeWithTag("solve:alreadySolved").assertIsDisplayed()
                            } else {
                                // Story 10.40: an unsolved accepted cube leaves the Solve tab's home for its solution.
                                assertTrue(flow.phase.value != SolvePhase.AlreadySolved)
                            }
                        }

                        is ScanOutcome.FellBackToEditor -> {
                            assertEquals(
                                decoded.stickers != null,
                                (flow.phase.value as SolvePhase.Editing).seeded,
                            )
                        }

                        ScanOutcome.Cancelled -> {
                            assertEquals(SolvePhase.Home, flow.phase.value)
                        }
                    }
                }
            } finally {
                scan.pause().stop().destroy()
            }
        } finally {
            main.pause().stop().destroy()
        }
    }

    /** Lets the analyzer thread and the main looper run what a tap or Back started. */
    private fun settle(model: GuidedScanViewModel) {
        model.analyzerExecutor.submit {}.get()
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
        model.analyzerExecutor.submit {}.get()
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
    }

    private fun shutter(model: GuidedScanViewModel) {
        rule.onNodeWithTag("scanCapture").performClick()
        model.analyzerExecutor.submit {}.get()
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        rule.runOnIdle { model.frozen?.let { model.endFreeze(it.id) } }
    }

    private fun waitForCamera(continuous: Boolean) {
        rule.awaitSynced { camera.receiver != null && camera.continuous == continuous }
    }

    private fun stats(color: Color) = FrameStats(List(9) { CellReading(ScanRouteTest.labs.getValue(color), true) }, 120.0, 0.0, 100.0, 12)

    private companion object {
        const val FACE_MARGIN_MS = 100L

        /** GH #406: the fake engine's timing body, in the debug pipeline's field order. */
        const val TIMING_BODY =
            "frames=3 read=2 fps=30.0 detectorMs=20.0/21.0/21.0 inferenceMs=18.0/19.0/19.0 fitMs=0.5/0.6/0.6 " +
                "sampleMs=1.0/1.1/1.1 mapMs=0.3/0.4/0.4 analyzerMs=22.0/24.0/24.0 fitted=2 observations=2"
    }

    private class FakeFrames : ScanFrameSource {
        @Volatile var receiver: ((ScanFrame) -> Unit)? = null

        @Volatile var continuous = false
        val meterCalls = mutableListOf<Boolean>()
        private lateinit var executor: ExecutorService

        private var unavailable: () -> Unit = { error("the camera was not started") }

        /** The camera fails, as the real source reports it (on main). */
        fun fail() = unavailable()

        /** How many preview views were made (only a camera phase's screen makes one) and how often the camera was started. */
        var previews = 0

        @Volatile var starts = 0

        override fun preview(context: Context): View {
            previews++
            return View(context)
        }

        /** The activity's own rule for whether a continuous frame is analysed now. */
        @Volatile var analyzing: () -> Boolean = { false }

        /** Story 10.37 E9: the supplier the activity registered, which the real camera reads for every frame. */
        @Volatile var savedCalibration: () -> CalibrationCenters? = { error("no supplier registered") }

        override fun savedCalibration(calibration: () -> CalibrationCenters?) {
            savedCalibration = calibration
        }

        /** The engine the activity last bound, which the real camera would feed (Story 10.34: swapped by a baseline run). */
        @Volatile var engine: ContinuousScanEngine? = null

        override fun continuousMode(
            engine: ContinuousScanEngine?,
            analyzing: () -> Boolean,
        ) {
            continuous = engine != null
            this.engine = engine
            this.analyzing = analyzing
        }

        override fun start(
            owner: ComponentActivity,
            executor: ExecutorService,
            onFrame: (ScanFrame) -> Unit,
            onUnavailable: () -> Unit,
        ) {
            this.executor = executor
            receiver = onFrame
            unavailable = onUnavailable
            starts++
        }

        override fun stop() {
            receiver = null
        }

        override fun meter() {
            meterCalls += true
        }

        /** GH #477: how often the activity released the cube metering. */
        @Volatile var meteringReleases = 0

        override fun releaseMetering() {
            meteringReleases++
        }

        /** Story 10.19: whether the fake camera has a flash unit (null: unknown, as before a camera is bound). */
        @Volatile var flash: Boolean? = null

        val torchCalls = java.util.concurrent.CopyOnWriteArrayList<Boolean>()
        val suspendCalls = java.util.concurrent.CopyOnWriteArrayList<Boolean>()

        override fun hasFlashUnit(): Boolean? = flash

        override fun torch(on: Boolean) {
            torchCalls += on
        }

        override fun suspendTorch(suspended: Boolean) {
            suspendCalls += suspended
        }

        /** The torch applies at once: the last state the activity asked for. */
        override fun torchApplied(): Boolean? = if (flash == true) torchCalls.lastOrNull() ?: false else null

        fun feed(
            frame: ScanFrame,
            beforeMainHandlesFrame: () -> Unit = {},
        ) {
            executor.submit { checkNotNull(receiver)(frame) }.get()
            beforeMainHandlesFrame()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
