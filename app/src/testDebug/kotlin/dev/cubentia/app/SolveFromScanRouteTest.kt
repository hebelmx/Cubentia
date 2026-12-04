package dev.cubentia.app

import android.Manifest
import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import dev.cubentia.app.camera.CameraModule
import dev.cubentia.app.camera.GuidedScanActivity
import dev.cubentia.app.camera.GuidedScanFlow
import dev.cubentia.app.camera.GuidedScanPhase
import dev.cubentia.app.camera.GuidedScanViewModel
import dev.cubentia.app.camera.ScanFrameSource
import dev.cubentia.app.di.SolverModule
import dev.cubentia.app.scan.QuickCheckContract
import dev.cubentia.app.scan.QuickCheckInput
import dev.cubentia.app.scan.ScanFlowContract
import dev.cubentia.app.scan.ScanLauncher
import dev.cubentia.app.scan.ScanOutcome
import dev.cubentia.app.solver.SolverLoad
import dev.cubentia.app.solver.SolverSource
import dev.cubentia.application.port.CubeSolver
import dev.cubentia.application.port.SolveResult
import dev.cubentia.application.session.SessionKind
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.FaceTurn
import dev.cubentia.domain.cube.Turn
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.CaptureQuality
import dev.cubentia.domain.recognition.CellReading
import dev.cubentia.domain.recognition.FaceSample
import dev.cubentia.domain.recognition.FrameStats
import dev.cubentia.domain.recognition.GuidedScanEffect
import dev.cubentia.domain.recognition.GuidedScanPlan
import dev.cubentia.domain.recognition.PhysicalObservation
import dev.cubentia.domain.recognition.ScanAssembler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@HiltAndroidTest
@UninstallModules(CameraModule::class, SolverModule::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
class SolveFromScanRouteTest {
    private companion object {
        const val KEPT_NOTE = "Your scan is here. Fill in the stickers it couldn't read."
    }

    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private val scramble =
        listOf(
            FaceTurn(Face.R, Turn.CLOCKWISE),
            FaceTurn(Face.U, Turn.COUNTERCLOCKWISE),
            FaceTurn(Face.F, Turn.HALF),
            FaceTurn(Face.L, Turn.CLOCKWISE),
        )
    private val cube = CubeState.SOLVED.apply(scramble)
    private val camera = ScanRouteTest.FakeFrames()

    @BindValue internal val frames: ScanFrameSource = camera

    @BindValue val launcher: ScanLauncher =
        object : ScanLauncher {
            override fun hasCamera(context: Context) = true

            override fun guidedScanIntent(context: Context) = Intent(context, GuidedScanActivity::class.java)
        }

    /** SolverModule is uninstalled here, so the method-shaped solve it provides is bound too (Story 15.3). */
    @BindValue val methodSolver: dev.cubentia.app.solver.MethodSolverFactory =
        dev.cubentia.app.solver.MethodSolverFactory {
            dev.cubentia.application.usecase
                .SolveByMethod(it)
        }

    /** SolverModule is uninstalled here, so its solve deadline and method-solve warm-up are bound too (Story 15.4). */
    @BindValue val solveDeadline: dev.cubentia.app.solver.SolveDeadline = dev.cubentia.app.solver.SolveDeadline.RELEASE

    @BindValue val warmUp: dev.cubentia.app.solver.MethodSolveWarmUp =
        dev.cubentia.app.solver.MethodSolveWarmUp(
            bundle = { null },
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob()),
            log = { _, _ -> },
        )

    @BindValue val solverSource: SolverSource =
        object : SolverSource {
            override val isReady = true

            override suspend fun load(onGenerating: () -> Unit): SolverLoad =
                SolverLoad.Ready(
                    CubeSolver {
                        assertEquals(cube.cubies, it)
                        SolveResult.Solved(scramble.asReversed().map(FaceTurn::inverse))
                    },
                )
        }

    @Before fun setup() {
        hilt.inject()
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA)
    }

    @Test fun acceptedScanGoesStraightToPlayback() =
        solveScan { main, scan, started ->
            rule.onNodeWithTag("scanEnterColors").assertIsDisplayed()
            captureCube(scan)
            rule.onNodeWithTag("review:enterColors").performScrollTo().assertIsDisplayed()
            rule.onNodeWithTag("review:accept").performScrollTo().performClick()
            val accepted = returnToSolve(main, scan, started, ScanOutcome.Accepted(cube)) as ScanOutcome.Accepted

            rule.onNodeWithTag("editor:accept").assertDoesNotExist()
            rule.awaitSynced {
                main.sessionHost.state.value.kind == SessionKind.SOLVE_PLAYBACK
            }
            // The playback started from the accepted scan holds its colors for this run's Quick Checks (GH #172).
            assertEquals(accepted.runScanColors, main.sessionHost.runScanColors())
            rule.onNodeWithTag("solvePlayback:screen").assertIsDisplayed()
            rule.onNodeWithTag("solutionPlayback").assertIsDisplayed()
            assertEquals(PhysicalObservation.Full(cube), main.sessionHost.state.value.observed)
        }

    @Test fun solvedScanShowsAlreadySolvedWithoutTheEditor() =
        solveScan { main, scan, started ->
            captureCube(scan, CubeState.SOLVED)
            rule.onNodeWithTag("review:accept").performScrollTo().performClick()
            returnToSolve(main, scan, started, ScanOutcome.Accepted(CubeState.SOLVED))

            rule.onNodeWithTag("editor:accept").assertDoesNotExist()
            rule.onNodeWithTag("solve:alreadySolved").assertIsDisplayed()
            rule.onNodeWithTag("solvePlayback:screen").assertDoesNotExist()
            assertNotEquals(SessionKind.SOLVE_PLAYBACK, main.sessionHost.state.value.kind)
        }

    @Test fun manualEntryFromTheViewfinderReturnsToTheEditorWithTheFallbackNote() =
        solveScan { main, scan, started ->
            rule.onNodeWithTag("scanEnterColors").assertIsDisplayed().performClick()
            returnToSolve(main, scan, started, ScanOutcome.FellBackToEditor())
            rule.onNodeWithTag("solve:scanNote").assertTextEquals("No scan this time. Enter your cube's colors here.")
            rule.onNodeWithTag("editor:accept").assertExists()
        }

    @Test fun manualEntryFromAnEditedReviewKeepsTheFixInTheSeededEditorWithoutAsking() =
        solveScan { main, scan, started ->
            captureCube(scan)
            dismissCoach()
            val index = 1
            val other = Color.entries.first { it != cube.toFacelets().colors[index] }
            rule.onNodeWithTag("sticker:$index").performScrollTo().performClick()
            rule.onNodeWithTag("swatch:${other.name}").performScrollTo().performClick()
            val fixed = reviewStickers(scan)
            assertEquals(other, fixed[index])
            rule.onNodeWithTag("review:enterColors").performScrollTo().performClick()
            rule.onNodeWithTag("review:discard").assertDoesNotExist()
            rule.waitForIdle()
            returnToSolve(main, scan, started, ScanOutcome.FellBackToEditor(fixed))
            rule.onNodeWithTag("solve:scanNote").assertTextEquals(KEPT_NOTE)
            assertEquals(stickerDescription(other, index), description("sticker:$index"))
        }

    @Test fun reviewCloseWithNoChangeOpensTheSeededEditorWithTheScan() =
        solveScan { main, scan, started ->
            captureCube(scan)
            val stickers = reviewStickers(scan)
            rule.onNodeWithTag("review:close").performScrollTo().performClick()
            rule.onNodeWithTag("review:discard").assertDoesNotExist()
            rule.waitForIdle()
            returnToSolve(main, scan, started, ScanOutcome.FellBackToEditor(stickers))
            rule.onNodeWithTag("solve:scanNote").assertTextEquals(KEPT_NOTE)
            // Every sticker was read, so the seeded Editor accepts the scanned cube as is.
            rule.onNodeWithTag("editor:accept").performScrollTo().assertIsEnabled()
            assertNotEquals(SessionKind.SOLVE_PLAYBACK, main.sessionHost.state.value.kind)
        }

    /**
     * GH #501 (Story 10.15 P9): after U R2 L2 a half turn of the U face alone is also a valid cube, so a six-face scan
     * that posed every face but U cannot tell its rotation. Closing that review unchanged seeds the Editor with U left.
     */
    @Test fun reviewCloseWithAnUnresolvedFaceRotationLeavesThatFaceToEnter() =
        solveScan { main, scan, started ->
            val state =
                CubeState.SOLVED.apply(
                    listOf(FaceTurn(Face.U, Turn.CLOCKWISE), FaceTurn(Face.R, Turn.HALF), FaceTurn(Face.L, Turn.HALF)),
                )
            val colors = state.toFacelets().colors
            val samples =
                Face.entries.map { face ->
                    FaceSample(
                        face = face,
                        orientationDegrees = 0,
                        stickers = colors.subList(face.ordinal * 9, face.ordinal * 9 + 9).map(ScanRouteTest.labs::getValue),
                        quality = CaptureQuality.ACCEPTABLE,
                        centerColor = Color.home(face),
                        // The net's top neighbour poses a face; U is left unposed.
                        upNeighborColor = Color.home(ScanAssembler.netNeighbors(face).first()).takeIf { face != Face.U },
                    )
                }
            assertEquals(listOf(Face.U), ScanAssembler.repromptFaces(samples, CalibrationCenters(ScanRouteTest.labs)))
            val review = checkNotNull(GuidedScanFlow.reviewOf(listOf(GuidedScanEffect.Done(samples)), null))
            val unset = listOf(0, 1, 2, 3, 5, 6, 7, 8)
            assertEquals(unset, review.review.blanks)
            val viewModel = ViewModelProvider(scan.get())[GuidedScanViewModel::class.java]
            rule.runOnIdle { viewModel.phase = review }
            rule.waitForIdle()
            dismissCoach()

            rule.onNodeWithTag("review:close").performScrollTo().performClick()
            rule.onNodeWithTag("review:discard").assertDoesNotExist()
            rule.waitForIdle()
            returnToSolve(main, scan, started, ScanOutcome.FellBackToEditor(review.review.stickers))

            rule.onNodeWithTag("solve:scanNote").assertTextEquals(KEPT_NOTE)
            rule.onNodeWithTag("editor:instruction").assertTextEquals("1 face left to enter: Up.")
            unset.forEach { index -> assertEquals("Not set sticker, up face, position ${index + 1}", description("sticker:$index")) }
            rule.onNodeWithTag("editor:accept").performScrollTo().assertIsNotEnabled()
        }

    @Test fun reviewCloseAfterAChangeAsksAndDiscardReturnsToSolveHome() =
        solveScan { main, scan, started ->
            captureCube(scan)
            dismissCoach()
            val other = Color.entries.first { it != cube.toFacelets().colors[1] }
            rule.onNodeWithTag("sticker:1").performScrollTo().performClick()
            rule.onNodeWithTag("swatch:${other.name}").performScrollTo().performClick()
            rule.onNodeWithTag("review:close").performScrollTo().performClick()
            // Dismissing keeps the review as is.
            rule.onNodeWithTag("review:discard:cancel").performClick()
            rule.onNodeWithTag("review:screen").assertIsDisplayed()
            assertEquals(other, reviewStickers(scan)[1])
            rule.onNodeWithTag("review:close").performScrollTo().performClick()
            rule.onNodeWithTag("review:discard:confirm").performClick()
            rule.waitForIdle()
            returnToSolve(main, scan, started, ScanOutcome.Cancelled)
            rule.onNodeWithTag("solve:scan").assertIsDisplayed()
            rule.onNodeWithTag("editor:accept").assertDoesNotExist()
        }

    @Test fun manualEntryAfterAPartialCaptureThatReadNoStickerOpensTheBlankEditorWithTheFallbackNote() =
        solveScan { main, scan, started ->
            captureCube(scan, faces = 2)
            val viewModel = ViewModelProvider(scan.get())[GuidedScanViewModel::class.java]
            val phase = viewModel.phase as GuidedScanPhase.Viewfinder
            assertEquals(2, phase.captured.size)
            val stickers = checkNotNull(GuidedScanFlow.fallbackStickers(phase, viewModel.saved))
            // Two faces without all six centers name no color: there is no scan to keep (PO 2026-12-03, GH #508).
            assertTrue(stickers.filterIndexed { index, _ -> index % 9 != 4 }.all { it == null })
            rule.onNodeWithTag("scanEnterColors").performClick()
            rule.waitForIdle()
            returnToSolve(main, scan, started, ScanOutcome.FellBackToEditor(stickers))
            rule.onNodeWithTag("solve:scanNote").assertTextEquals("No scan this time. Enter your cube's colors here.")
            rule.onNodeWithTag("editor:instruction").assertTextEquals("6 faces left to enter: Up, Front, Right, Back, Left, Down.")
            rule.onNodeWithTag("editor:accept").performScrollTo().assertIsNotEnabled()
        }

    @Test fun manualEntryFromTheDenialCardOpensTheBlankEditorWithTheFallbackNote() =
        solveScan { main, scan, started ->
            val viewModel = ViewModelProvider(scan.get())[GuidedScanViewModel::class.java]
            rule.runOnIdle { viewModel.phase = GuidedScanPhase.Denied(permanent = false) }
            rule.onNodeWithText("Enter colors instead").performClick()
            rule.waitForIdle()
            returnToSolve(main, scan, started, ScanOutcome.FellBackToEditor())
            rule.onNodeWithTag("solve:scanNote").assertTextEquals("No scan this time. Enter your cube's colors here.")
        }

    @Test fun calibrationFromASolveReviewOffersManualEntryBackToTheEditor() =
        solveScan { main, scan, started ->
            captureCube(scan)
            val viewModel = ViewModelProvider(scan.get())[GuidedScanViewModel::class.java]
            val review = viewModel.phase as GuidedScanPhase.Review
            rule.runOnIdle { viewModel.phase = GuidedScanPhase.Calibration(fromReview = review) }
            rule.waitForIdle()
            rule.onNodeWithTag("calibration:prompt").assertIsDisplayed()
            rule.onNodeWithTag("scanEnterColors").assertIsDisplayed().performClick()
            rule.waitForIdle()
            returnToSolve(main, scan, started, ScanOutcome.FellBackToEditor(review.review.stickers))
            rule.onNodeWithTag("solve:scanNote").assertTextEquals(KEPT_NOTE)
        }

    @Test fun fullQuickCheckKeepsManualEntryOutOfItsViewfinderAndReview() {
        val context = RuntimeEnvironment.getApplication()
        val intent = QuickCheckContract(launcher).createIntent(context, QuickCheckInput(Face.entries.toSet(), fullScan = true))
        withScan(intent) { scan ->
            rule.onNodeWithTag("scanCapture").assertIsDisplayed()
            rule.onNodeWithTag("scanEnterColors").assertDoesNotExist()
            captureCube(scan)
            rule.onNodeWithTag("review:accept").performScrollTo().assertIsEnabled()
            rule.onNodeWithTag("review:enterColors").assertDoesNotExist()
        }
    }

    @Test fun partialQuickCheckKeepsManualEntryOutOfItsViewfinder() {
        val intent =
            Intent(RuntimeEnvironment.getApplication(), GuidedScanActivity::class.java)
                .putExtra(QuickCheckContract.EXTRA_FACES, arrayOf(Face.U.name, Face.R.name))
        withScan(intent) {
            rule.onNodeWithTag("scanCapture").assertIsDisplayed()
            rule.onNodeWithTag("scanEnterColors").assertDoesNotExist()
        }
    }

    @Test fun settingsCalibrationKeepsManualEntryOutOfTheViewfinder() {
        val intent =
            Intent(RuntimeEnvironment.getApplication(), GuidedScanActivity::class.java)
                .putExtra(GuidedScanActivity.CALIBRATION_MODE, true)
        withScan(intent) {
            rule.onNodeWithTag("calibration:prompt").assertIsDisplayed()
            rule.onNodeWithTag("scanEnterColors").assertDoesNotExist()
        }
    }

    private fun dismissCoach() {
        if (rule.onAllNodesWithTag("review:coach").fetchSemanticsNodes().isNotEmpty()) {
            rule.onNodeWithTag("review:coach").performClick()
        }
    }

    private fun reviewStickers(scan: ActivityController<GuidedScanActivity>): List<Color?> =
        (ViewModelProvider(scan.get())[GuidedScanViewModel::class.java].phase as GuidedScanPhase.Review).review.stickers

    private fun description(tag: String): String =
        rule
            .onNodeWithTag(tag)
            .fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription]
            .single()

    private fun stickerDescription(
        color: Color,
        index: Int,
    ): String {
        val context = RuntimeEnvironment.getApplication()
        val colorName =
            context.getString(
                dev.cubentia.app.ui.editor
                    .colorName(color),
            )
        val face = context.getString(dev.cubentia.app.ui.editor.FACE_NAMES[index / 9])
        return context.getString(R.string.editor_sticker, colorName, face, index % 9 + 1)
    }

    private fun captureCube(
        scan: ActivityController<GuidedScanActivity>,
        state: CubeState = cube,
        faces: Int = GuidedScanPlan.steps.size,
    ) {
        val viewModel = ViewModelProvider(scan.get())[GuidedScanViewModel::class.java]
        val colors = state.toFacelets().colors
        GuidedScanPlan.steps.take(faces).forEach { step ->
            val start = step.face.ordinal * 9
            val cells = colors.subList(start, start + 9).map { CellReading(ScanRouteTest.labs.getValue(it), true) }
            camera.feed(FrameStats(cells, 120.0, 0.0, 100.0, 12), null)
            rule.waitForIdle()
            viewModel.frozen?.let { viewModel.endFreeze(it.id) }
            rule.waitForIdle()
        }
    }

    private fun solveScan(body: (MainActivity, ActivityController<GuidedScanActivity>, Intent) -> Unit) {
        val main = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            rule.awaitSynced { rule.onAllNodesWithTag("welcome:imNew").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("welcome:imNew").performClick()
            rule.onNodeWithTag("nav:solve").performClick()
            rule.onNodeWithTag("solve:scan").performClick()
            val activity = shadowOf(main.get())
            rule.awaitSynced {
                activity.peekNextStartedActivityForResult() != null
            }
            val started = activity.nextStartedActivityForResult.intent
            assertEquals(GuidedScanActivity::class.java.name, started.component?.className)
            // A Solve-tab scan seeds its Editor from a fallback (GH #321).
            assertTrue(started.getBooleanExtra(ScanFlowContract.EXTRA_SEEDS_EDITOR, false))
            withScan(started) { body(main.get(), it, started) }
        } finally {
            main.pause().stop().destroy()
        }
    }

    private fun withScan(
        intent: Intent,
        body: (ActivityController<GuidedScanActivity>) -> Unit,
    ) {
        val scan = setupScan(intent)
        try {
            rule.awaitSynced { camera.starts > 0 }
            rule.waitForIdle()
            body(scan)
        } finally {
            if (scan.get().lifecycle.currentState != Lifecycle.State.DESTROYED) scan.pause().stop().destroy()
        }
    }

    private fun returnToSolve(
        main: MainActivity,
        scan: ActivityController<GuidedScanActivity>,
        started: Intent,
        expected: ScanOutcome,
    ): ScanOutcome {
        val result = shadowOf(scan.get())
        val decoded = ScanFlowContract.decode(result.resultCode, result.resultIntent)
        // With no saved calibration, a guided run also returns its measured centers (GH #172).
        val accepted = decoded as? ScanOutcome.Accepted
        assertEquals(expected, accepted?.copy(runScanColors = null) ?: decoded)
        if (accepted != null) assertNotNull(accepted.runScanColors)
        shadowOf(main).receiveResult(started, result.resultCode, result.resultIntent)
        scan.pause().stop().destroy()
        rule.waitForIdle()
        return decoded
    }
}
