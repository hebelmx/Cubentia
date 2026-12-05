package dev.cubentia.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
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
import dev.cubentia.app.camera.CornerFrame
import dev.cubentia.app.camera.GuidedScanActivity
import dev.cubentia.app.camera.GuidedScanPhase
import dev.cubentia.app.camera.GuidedScanViewModel
import dev.cubentia.app.camera.ScanFrame
import dev.cubentia.app.camera.ScanFrameSource
import dev.cubentia.app.scan.CaseCaptureContract
import dev.cubentia.app.scan.CaseCaptureOutcome
import dev.cubentia.app.scan.ScanFlowContract
import dev.cubentia.app.scan.ScanLauncher
import dev.cubentia.app.scan.ScanOutcome
import dev.cubentia.app.ui.recognize.RecognizeFlowViewModel
import dev.cubentia.app.ui.recognize.RecognizePhase
import dev.cubentia.application.port.CalibrationLoad
import dev.cubentia.application.port.CalibrationRepository
import dev.cubentia.application.port.CalibrationWrite
import dev.cubentia.application.session.SessionEvent
import dev.cubentia.application.session.SessionKind
import dev.cubentia.application.usecase.Recognition
import dev.cubentia.application.usecase.RecognizeCase
import dev.cubentia.application.usecase.UpdateCalibration
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.cube.NotationResult
import dev.cubentia.domain.cube.Orientation
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.CalibrationSession
import dev.cubentia.domain.recognition.CellReading
import dev.cubentia.domain.recognition.FrameStats
import dev.cubentia.domain.recognition.GuidedScanPlan
import dev.cubentia.domain.recognition.Lab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Duration
import java.util.concurrent.ExecutorService
import javax.inject.Inject

@HiltAndroidTest
@UninstallModules(CameraModule::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
class CaseRecognitionRouteTest {
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val rule = createComposeRule()

    @Inject lateinit var updateCalibration: UpdateCalibration

    @Inject lateinit var repository: CalibrationRepository
    private val camera = FakeCamera()

    @BindValue internal val frames: ScanFrameSource = camera
    private val content = ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded

    @BindValue val launcher: ScanLauncher =
        object : ScanLauncher by CameraScanLauncher() {
            override fun hasCamera(context: Context) = true

            override fun cameraDenied(context: Context) = denied
        }

    private var denied = false

    @Test
    fun libraryOpensTheGuidedScanAndItsAcceptedCubeNamesTheCaseWithoutTouchingTheLiveSession() {
        fromLibrary(before = ::startLesson) { main, intent, returnResult ->
            assertNull(intent.extras?.keySet()?.takeIf { it.isNotEmpty() })
            val session = main.sessionHost.state.value
            val activity = setupScan(intent)
            try {
                rule.awaitSynced { camera.receiver != null }
                assertEquals(false, camera.corner)
                captureCube(ViewModelProvider(activity.get())[GuidedScanViewModel::class.java], oll26())
                rule.onNodeWithTag("review:accept").performScrollTo().performClick()
                rule.awaitSynced { activity.get().isFinishing }
                val scan = shadowOf(activity.get())
                val outcome = ScanFlowContract.decode(scan.resultCode, scan.resultIntent) as ScanOutcome.Accepted
                assertEquals(oll26(), outcome.state)
                ShadowLog.clear()
                returnResult(scan.resultCode, scan.resultIntent)
            } finally {
                activity.pause().stop().destroy()
            }
            // The matcher is built off the main thread (GH #505).
            rule.awaitSynced { rule.onAllNodesWithTag("recognize:match").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("OLL 26", substring = true).assertIsDisplayed()
            assertRecognizeRecord("""outcome=UNIQUE case=case-oll-26 candidates=- captures=-""")
            assertEquals(session, main.sessionHost.state.value)

            rule.mainClock.autoAdvance = false
            rule.onNodeWithTag("recognize:match").performClick()
            rule.mainClock.advanceTimeByFrame()
            rule.mainClock.advanceTimeByFrame()
            rule.onNodeWithTag("playback:playPause").assertContentDescriptionEquals("Pause")
            rule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun closingTheScanOpenedFromLibraryReturnsToTheLibrary() {
        fromLibrary { _, intent, returnResult ->
            val activity = setupScan(intent)
            try {
                rule.awaitSynced { camera.receiver != null }
                rule.onNodeWithTag("scanClose").performClick()
                val scan = shadowOf(activity.get())
                assertEquals(ScanOutcome.Cancelled, ScanFlowContract.decode(scan.resultCode, scan.resultIntent))
                returnResult(scan.resultCode, scan.resultIntent)
            } finally {
                activity.pause().stop().destroy()
            }
            rule.waitForIdle()
            rule.onNodeWithTag("library:recognize").assertIsDisplayed()
        }
    }

    @Test
    fun enterColorsInsteadInTheScanOpenedFromLibraryOpensTheRecognizeEditor() {
        fromLibrary { _, intent, returnResult ->
            val activity = setupScan(intent)
            try {
                rule.awaitSynced { camera.receiver != null }
                rule.onNodeWithTag("scanEnterColors").performClick()
                val scan = shadowOf(activity.get())
                returnResult(scan.resultCode, scan.resultIntent)
            } finally {
                activity.pause().stop().destroy()
            }
            rule.waitForIdle()
            rule.onNodeWithText("No scan this time. Enter your cube's colors here.").assertIsDisplayed()
            rule.onNodeWithTag("editor:accept").assertExists()
        }
    }

    @Test
    fun caseCaptureRunsCalibrationAndCapturesBothCornersBeforeReturningTheResult() {
        caseCapture { activity ->
            waitFor("calibration:prompt")
            assertEquals(false, camera.corner)
            rule.onNodeWithTag("quickScan:counter").assertDoesNotExist()
            val vm = ViewModelProvider(activity.get())[GuidedScanViewModel::class.java]
            saveCalibration(vm)
            waitFor("quickScan:counter")
            rule.awaitSynced { camera.corner && camera.receiver != null }
            assertEquals(true, runBlocking { repository.load() } is CalibrationLoad.Loaded)
            rule.onNodeWithTag("quickScan:counter").assertTextEquals("1 / 2")
            rule.onNodeWithText("Hold yellow on top, with one corner facing you.").assertIsDisplayed()
            rule.onNodeWithTag("scanNet").assertDoesNotExist()
            camera.feed(Color.YELLOW, Color.GREEN, Color.ORANGE)
            shutter(vm)
            rule.onNodeWithTag("quickScan:counter").assertTextEquals("2 / 2")
            rule.onNodeWithText("Now turn the cube halfway, yellow still on top, so the opposite corner faces you.").assertIsDisplayed()
            camera.feed(Color.YELLOW, Color.GREEN, Color.ORANGE)
            shutter(vm)
            rule
                .onNodeWithText(
                    "That looks like the same corner — turn the cube halfway so the opposite corner faces you.",
                ).assertIsDisplayed()
            camera.feed(Color.YELLOW, Color.BLUE, Color.RED)
            shutter(vm)
            rule.awaitSynced { activity.get().isFinishing }
            val scan = shadowOf(activity.get())
            val outcome = CaseCaptureContract.decode(scan.resultCode, scan.resultIntent) as CaseCaptureOutcome.Captured
            assertEquals(2, outcome.views.size)
            ShadowLog.clear()
            val flow = RecognizeFlowViewModel()
            flow.onCapture(outcome)
            flow.evaluate(recognizeCase())
            assertEquals(RecognizePhase.Result(Recognition.LastLayerSolved), flow.phase.value)
            assertRecognizeRecord("""outcome=LL_SOLVED case=- candidates=- captures=2""")
        }
    }

    @Test
    fun anUnusableSavedCalibrationOpensColorCalibrationThenStartsTheCornerCapture() {
        caseCapture(::saveUnusableCalibration) { activity ->
            waitFor("calibration:prompt")
            val vm = ViewModelProvider(activity.get())[GuidedScanViewModel::class.java]
            assertNull(vm.caseCapture)
            saveCalibration(vm)
            waitFor("quickScan:counter")
            rule.awaitSynced { camera.corner && camera.receiver != null }
            camera.feed(Color.YELLOW, Color.GREEN, Color.ORANGE)
            shutter(vm)
            rule.onNodeWithTag("quickScan:counter").assertTextEquals("2 / 2")
        }
    }

    @Test
    fun closingUnsavedCalibrationCancelsTheCaseCapture() = closeUnsavedCalibration {}

    @Test
    fun closingTheCalibrationOpenedForAnUnusableOneCancelsTheCaseCapture() = closeUnsavedCalibration(::saveUnusableCalibration)

    private fun closeUnsavedCalibration(given: () -> Unit) {
        caseCapture(given) { activity ->
            waitFor("calibration:prompt")
            rule.onNodeWithTag("scanClose").performClick()
            val scan = shadowOf(activity.get())
            assertEquals(CaseCaptureOutcome.Cancelled, CaseCaptureContract.decode(scan.resultCode, scan.resultIntent))
        }
    }

    @Test
    fun savedCalibrationOpensASingleExtraHoldWithoutACounterAndOffersTheEditor() {
        hilt.inject()
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context).grantPermissions(Manifest.permission.CAMERA)
        assertEquals(CalibrationWrite.Saved, runBlocking { updateCalibration(CalibrationCenters(ScanRouteTest.labs)) })
        val activity = setupScan(launcher.caseCaptureIntent(context, 1))
        try {
            waitFor("quickScan:outline")
            rule.onNodeWithTag("calibration:prompt").assertDoesNotExist()
            rule.onNodeWithTag("quickScan:counter").assertDoesNotExist()
            rule.onNodeWithText("Hold yellow on top, with one corner facing you.").assertIsDisplayed()
            rule.onNodeWithTag("scanEnterColors").performClick()
            val scan = shadowOf(activity.get())
            assertEquals(CaseCaptureOutcome.FellBackToEditor, CaseCaptureContract.decode(scan.resultCode, scan.resultIntent))
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @Test
    fun recordedDenialFromLibraryOpensTheRecognizeEditorAndStartsNoScan() {
        denied = true
        hilt.inject()
        val main = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            waitFor("welcome:imNew")
            rule.onNodeWithTag("welcome:imNew").performClick()
            rule.onNodeWithTag("nav:library").performClick()
            rule.onNodeWithTag("library:recognize").performClick()
            rule.awaitSynced {
                rule.onAllNodesWithText("Camera access is off, so enter your cube's colors here.").fetchSemanticsNodes().isNotEmpty()
            }
            assertNull(shadowOf(main.get()).peekNextStartedActivityForResult())
        } finally {
            main.pause().stop().destroy()
        }
    }

    /** GH #505 (PO decision 2026-12-03): a tap on an incomplete corner view says why at once; nothing is captured. */
    @Test
    fun aShutterTapOnAnIncompleteViewShowsThePlainSurfaceLineAtOnce() {
        hilt.inject()
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context).grantPermissions(Manifest.permission.CAMERA)
        // GH #501: Case capture's calibration choice is unchanged, so a torch-on one is read here, also over a kept torch-off one.
        val torchless = CalibrationCenters(ScanRouteTest.labs.mapValues { (_, lab) -> Lab(lab.l - 5.0, lab.a, lab.b) }, torchOn = false)
        assertEquals(CalibrationWrite.Saved, runBlocking { updateCalibration(torchless) })
        assertEquals(CalibrationWrite.Saved, runBlocking { updateCalibration(CalibrationCenters(ScanRouteTest.labs, torchOn = true)) })
        val stored = (runBlocking { repository.load() } as CalibrationLoad.Loaded).calibration
        assertEquals(true, stored?.torchOn)
        val activity = setupScan(launcher.caseCaptureIntent(context, 2))
        try {
            waitFor("quickScan:outline")
            val vm = ViewModelProvider(activity.get())[GuidedScanViewModel::class.java]
            rule.awaitSynced { camera.corner && camera.receiver != null }
            assertEquals(stored, vm.saved)
            rule.onNodeWithText("Try a plain, light surface.").assertDoesNotExist()
            shutter(vm)
            rule.onNodeWithText("Try a plain, light surface.").assertIsDisplayed()
            rule.onNodeWithTag("quickScan:counter").assertTextEquals("1 / 2")
            camera.feed(Color.YELLOW, Color.GREEN, Color.ORANGE)
            rule.onNodeWithText("Try a plain, light surface.").assertDoesNotExist()
        } finally {
            activity.pause().stop().destroy()
        }
    }

    /** A stored calibration that fails `StickerClassifier.isValid`, written past `UpdateCalibration`'s checks. */
    private fun saveUnusableCalibration() {
        val unusable = CalibrationCenters(ScanRouteTest.labs + (Color.WHITE to Lab(200.0, 0.0, 0.0)))
        assertEquals(CalibrationWrite.Saved, runBlocking { repository.save(unusable) })
    }

    private fun saveCalibration(vm: GuidedScanViewModel) {
        rule.runOnIdle {
            var session = CalibrationSession()
            GuidedScanPlan.steps.forEach { step ->
                val lab = ScanRouteTest.labs.getValue(step.centerColor)
                session = session.offer(CellReading(lab, true)).keep()
            }
            vm.phase = (vm.phase as GuidedScanPhase.Calibration).copy(session = session)
        }
        rule.onNodeWithTag("calibration:save").performClick()
    }

    /** The retained two-corner capture, started directly: no app entry point reaches it (Story 11.4). */
    private fun caseCapture(
        given: () -> Unit = {},
        block: (ActivityController<GuidedScanActivity>) -> Unit,
    ) {
        hilt.inject()
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context).grantPermissions(Manifest.permission.CAMERA)
        given()
        val activity = setupScan(launcher.caseCaptureIntent(context, 2))
        try {
            block(activity)
        } finally {
            activity.pause().stop().destroy()
        }
    }

    private fun fromLibrary(
        before: (MainActivity) -> Unit = {},
        block: (MainActivity, Intent, (Int, Intent?) -> Unit) -> Unit,
    ) {
        hilt.inject()
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA)
        val main = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            waitFor("welcome:imNew")
            rule.onNodeWithTag("welcome:imNew").performClick()
            before(main.get())
            rule.onNodeWithTag("nav:library").performClick()
            rule.onNodeWithTag("library:recognize").performClick()
            val activity = shadowOf(main.get())
            rule.awaitSynced {
                activity.peekNextStartedActivityForResult() != null
            }
            val intent = activity.nextStartedActivityForResult.intent
            assertEquals(GuidedScanActivity::class.java.name, intent.component?.className)
            block(main.get(), intent) { code, data -> activity.receiveResult(intent, code, data) }
        } finally {
            main.pause().stop().destroy()
        }
    }

    /** A live lesson session that a recognition must leave as it is. */
    private fun startLesson(main: MainActivity) {
        val lesson =
            content.bundle.stages
                .first()
                .lessons
                .first()
        runBlocking {
            main.sessionHost.restore(content.bundle)
            main.sessionHost.dispatch { SessionEvent.LessonStarted(lesson, content.bundle.tutorConfig, it) }
        }
        rule.waitForIdle()
        assertEquals(SessionKind.LESSON, main.sessionHost.state.value.kind)
    }

    /** Solved with yellow on top, then the OLL 26 sequence, in the home frame the Guided Scan returns. */
    private fun oll26(): CubeState {
        val moves = (Notation.parse("R U R' U R U2 R'") as NotationResult.Parsed).moves
        return CubeState.SOLVED
            .reoriented(Orientation.of(Face.D, Face.F))
            .apply(moves)
            .reoriented(Orientation.HOME)
    }

    private fun captureCube(
        model: GuidedScanViewModel,
        state: CubeState,
    ) {
        val colors = state.toFacelets().colors
        GuidedScanPlan.steps.forEach { step ->
            val start = step.face.ordinal * 9
            val cells = colors.subList(start, start + 9).map { CellReading(ScanRouteTest.labs.getValue(it), true) }
            camera.feedFace(FrameStats(cells, 120.0, 0.0, 100.0, 12))
            rule.waitForIdle()
            model.frozen?.let { model.endFreeze(it.id) }
            rule.waitForIdle()
        }
    }

    private fun recognizeCase() = checkNotNull(RecognizeCase.of(content.bundle.cases, content.bundle.algorithms))

    private fun assertRecognizeRecord(fields: String) {
        val records = ShadowLog.getLogsForTag(ScanDiagnostics.TAG).map { it.msg }.filter { it.startsWith("recognize run ") }
        assertEquals(1, records.size)
        val record = Regex("""recognize run elapsedMs=\d+ $fields device=[A-Za-z0-9-]+""")
        assertTrue(records.single(), record.matches(records.single()))
    }

    private fun waitFor(tag: String) {
        rule.awaitSynced {
            rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun shutter(model: GuidedScanViewModel) {
        rule.onNodeWithTag("scanCapture").performClick()
        model.analyzerExecutor.submit {}.get()
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
    }

    private class FakeCamera : ScanFrameSource {
        @Volatile var receiver: ((ScanFrame) -> Unit)? = null

        @Volatile var corner = false
        private lateinit var executor: ExecutorService

        override fun preview(context: Context) = View(context)

        override fun cornerMode(enabled: Boolean) {
            corner = enabled
        }

        override fun start(
            owner: ComponentActivity,
            executor: ExecutorService,
            onFrame: (ScanFrame) -> Unit,
            onUnavailable: () -> Unit,
        ) {
            this.executor = executor
            receiver = onFrame
        }

        override fun stop() {
            receiver = null
        }

        override fun meter() = Unit

        /** Holds one face steadily in front of the Guided Scan. */
        fun feedFace(stats: FrameStats) {
            repeat(16) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                executor.submit { checkNotNull(receiver)(ScanFrame(stats, 0) { null }) }.get()
                shadowOf(Looper.getMainLooper()).idle()
            }
        }

        fun feed(vararg colors: Color) {
            assertNotNull(receiver)
            val faces =
                colors.map { color ->
                    FrameStats(List(9) { CellReading(ScanRouteTest.labs.getValue(color), true) }, 120.0, 0.0, 100.0, 12)
                }
            executor.submit { checkNotNull(receiver)(ScanFrame(faces.first(), 0, corner = CornerFrame(true, faces))) }.get()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
