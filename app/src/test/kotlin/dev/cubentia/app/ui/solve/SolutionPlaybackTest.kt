package dev.cubentia.app.ui.solve

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.preferences.PreferenceProvider
import dev.cubentia.app.preferences.PreferenceStore
import dev.cubentia.app.render.Cube3DRenderer
import dev.cubentia.app.render.RenderedArrow
import dev.cubentia.app.render.RenderedArrowKey
import dev.cubentia.app.scan.QuickCheckCapture
import dev.cubentia.app.session.SessionHost
import dev.cubentia.app.session.TickingClock
import dev.cubentia.app.ui.a11y.assertUncheckedPhysicalModeContrast
import dev.cubentia.app.ui.lesson.assertQuickCheckResult
import dev.cubentia.app.ui.lesson.quickCheckPartial
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.app.ui.theme.DarkTokens
import dev.cubentia.app.ui.theme.LightTokens
import dev.cubentia.app.ui.theme.Spacing
import dev.cubentia.application.preference.PlaybackView
import dev.cubentia.application.preference.Preference
import dev.cubentia.application.session.CubeMode
import dev.cubentia.application.session.SessionEvent
import dev.cubentia.application.session.SessionState
import dev.cubentia.application.session.SyncState
import dev.cubentia.application.session.reduce
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.FaceTurn
import dev.cubentia.domain.cube.Move
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.cube.Turn
import dev.cubentia.domain.input.ViewOrbit
import dev.cubentia.domain.playback.MoveNote
import dev.cubentia.domain.playback.PlaybackSpeed
import dev.cubentia.domain.recognition.PhysicalObservation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.time.Instant

/** Story 3.6 AC 2: a `SOLVE_PLAYBACK` session's Solution through the shared transport, with generated notes. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp")
class SolutionPlaybackTest {
    @get:Rule
    val rule = createComposeRule()

    private val strings =
        ContentStrings((ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle.strings)

    private val r = FaceTurn(Face.R, Turn.CLOCKWISE)
    private val u = FaceTurn(Face.U, Turn.CLOCKWISE)
    private val f = FaceTurn(Face.F, Turn.CLOCKWISE)
    private val scrambled = CubeState.SOLVED.apply(r, u, f)
    private val solution: List<Move> = listOf(f.inverse(), u.inverse(), r.inverse())

    private lateinit var state: SolutionPlaybackState
    private lateinit var accessibilityHost: android.view.View

    private fun session(
        start: CubeState = scrambled,
        moves: List<Move> = solution,
    ): SessionState = reduce(SessionState.IDLE, SessionEvent.SolvePlaybackStarted(start, moves, Instant.fromEpochMilliseconds(0))).state

    private fun show(
        session: SessionState = session(),
        store: PreferenceStore = netPreferences(),
        events: MutableList<SessionEvent>? = null,
    ) {
        val host = SessionHost(TickingClock(), Dispatchers.Unconfined)
        runBlocking { host.dispatch { SessionEvent.SolvePlaybackStarted(session.entry, session.solution, it) } }
        rule.setContent {
            accessibilityHost = androidx.compose.ui.platform.LocalView.current
            val current by host.state.collectAsState()
            CubentiaTheme {
                PreferenceProvider(store) {
                    state =
                        rememberSolutionPlaybackState(current, reduceMotion = true, onEvent = { event ->
                            events?.add(event)
                            runBlocking { host.dispatch { event } }
                        })
                    SolutionPlayback(state, strings, Modifier.fillMaxSize())
                }
            }
        }
        rule.waitForIdle()
    }

    private fun assertDirectTraversal(
        firstTag: String,
        secondTag: String,
    ) {
        val app =
            androidx.test.core.app.ApplicationProvider
                .getApplicationContext<Application>()
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.view.accessibility.AccessibilityManager::class.java)).apply {
            setEnabled(true)
            setTouchExplorationEnabled(true)
            setEnabledAccessibilityServiceList(listOf(android.accessibilityservice.AccessibilityServiceInfo()))
        }
        val firstId = rule.onNodeWithTag(firstTag).fetchSemanticsNode().id
        val secondId = rule.onNodeWithTag(secondTag).fetchSemanticsNode().id
        val nextId =
            rule.runOnIdle {
                val provider = checkNotNull(accessibilityHost.accessibilityNodeProvider)
                val key = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"
                val info = checkNotNull(provider.createAccessibilityNodeInfo(firstId))
                provider.addExtraDataToAccessibilityNodeInfo(firstId, info, key, null)
                info.extras.getInt(key, -1)
            }
        assertEquals("Expected $secondTag immediately after $firstTag in platform traversal", secondId, nextId)
    }

    private fun netPreferences() = PreferenceStore().apply { update(Preference.PlaybackViewChoice(PlaybackView.NET_2D)) }

    private fun tag(name: String) = rule.onNodeWithTag("playback:$name")

    private fun click(name: String) {
        tag(name).performClick()
        rule.waitForIdle()
    }

    /** What the announcer holds, in its polite live region; null when it is quiet, with neither. */
    private fun announced(): String? {
        val config = rule.onNodeWithTag("playback:announce").fetchSemanticsNode().config
        val text = config.getOrNull(SemanticsProperties.ContentDescription)?.single()
        assertEquals(text?.let { LiveRegionMode.Polite }, config.getOrNull(SemanticsProperties.LiveRegion))
        return text
    }

    private fun clickAndAnnounce(tag: String): String? {
        rule.onNodeWithTag(tag).performScrollTo().performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        assertEquals(null, announced())
        rule.mainClock.advanceTimeBy(400)
        return announced()
    }

    private fun noteLiveRegion() =
        rule
            .onNodeWithTag("playback:note")
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.LiveRegion)

    /** GH #559: the platform tree keeps the announcement while the transport pane clips the visible note away. */
    @Test
    @Config(qualifiers = "w384dp-h280dp")
    fun theAnnouncementStaysInThePlatformTreeWhileTheNoteIsClipped() {
        show(store = netPreferences())
        rule.waitForIdle()
        val app =
            androidx.test.core.app.ApplicationProvider
                .getApplicationContext<Application>()
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.view.accessibility.AccessibilityManager::class.java)).apply {
            setEnabled(true)
            setTouchExplorationEnabled(true)
            setEnabledAccessibilityServiceList(listOf(android.accessibilityservice.AccessibilityServiceInfo()))
        }

        fun noteHeight() =
            rule
                .onNodeWithTag("playback:note")
                .fetchSemanticsNode()
                .boundsInRoot.height
        assertEquals(0f, noteHeight())
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("playback:forward").performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(400)
        assertEquals(0f, noteHeight())
        val id = rule.onNodeWithTag("playback:announce").fetchSemanticsNode().id
        rule.runOnUiThread {
            val info = checkNotNull(checkNotNull(accessibilityHost.accessibilityNodeProvider).createAccessibilityNodeInfo(id))
            assertEquals(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE, info.liveRegion)
            assertEquals(strings.resolve(MoveNote.of(solution[0])), info.contentDescription.toString())
            assertTrue(info.isVisibleToUser)
        }
    }

    /** GH #559: the note scrolls with the controls, where TalkBack says nothing, so an announcer outside speaks it. */
    @Test
    fun theNoteOfEitherModeIsSpokenByTheAnnouncerAndIsNeverALiveRegionItself() {
        show(store = netPreferences())

        fun noteOf(move: Move) = strings.resolve(MoveNote.of(move))
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(500)
        assertEquals(null, announced())
        assertEquals(null, noteLiveRegion())
        assertEquals(noteOf(solution[0]), clickAndAnnounce("playback:forward"))
        rule.mainClock.advanceTimeBy(2_000)
        assertEquals(null, announced())

        rule.mainClock.autoAdvance = true
        click("followOnMyCube")
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        assertEquals(null, noteLiveRegion())
        rule.mainClock.autoAdvance = false
        // *Done* moves to the next step, whose note is the next instruction.
        assertEquals(noteOf(solution[state.position + 1]), clickAndAnnounce("playback:done"))
    }

    @Test
    fun the3DArrowFollowsTheCurrentMoveAndResetViewKeepsThePosition() {
        val store = PreferenceStore()
        show(store = store)
        rule.onNodeWithTag("stage:viewRotated").assertDoesNotExist()
        click("forward")
        click("forward")
        assertEquals(2, state.position)
        rule
            .onNodeWithTag("cube3d")
            .assert(SemanticsMatcher.expectValue(RenderedArrowKey, RenderedArrow(Notation.format(solution[1]), 1f)))

        val cube = state.renderer as Cube3DRenderer
        rule.runOnIdle { cube.rotateView(ViewOrbit.STEP_DEGREES, 0.0) }
        assertNotEquals(ViewOrbit.DEFAULT, cube.orbit)
        val badge = rule.onNodeWithTag("stage:viewRotated")
        // Virtual Solution Playback has no frame label, so the badge is first on the stage.
        rule.onNodeWithTag("stage:frame").assertDoesNotExist()
        badge.assertExists()
        assertDirectTraversal("stage:viewRotated", "cube3d")
        // Switching to the 2D net hides the badge even while the 3D renderer was rotated.
        click("viewSwitch")
        rule.onNodeWithTag("net").assertExists()
        rule.onNodeWithTag("stage:viewRotated").assertDoesNotExist()
        click("viewSwitch")
        val restoredCube = state.renderer as Cube3DRenderer
        rule.runOnIdle { restoredCube.rotateView(ViewOrbit.STEP_DEGREES, 0.0) }
        rule.onNodeWithTag("stage:viewRotated").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("stage:viewRotated").assertDoesNotExist()
        assertEquals(ViewOrbit.DEFAULT, restoredCube.orbit)
        assertEquals(2, state.position)

        // The rotated badge also starts at the left edge in physical 3D playback.
        click("followOnMyCube")
        val physicalCube = state.renderer as Cube3DRenderer
        rule.runOnIdle { physicalCube.rotateView(ViewOrbit.STEP_DEGREES, 0.0) }
        rule.waitForIdle()
        rule.onNodeWithTag("stage:frame").assertDoesNotExist()
        rule.onNodeWithTag("stage:viewRotated").assertExists()
        val stageBounds = rule.onNodeWithTag("cube3d").fetchSemanticsNode().boundsInRoot
        val badgeBounds = rule.onNodeWithTag("stage:viewRotated").fetchSemanticsNode().boundsInRoot
        assertEquals(stageBounds.left, badgeBounds.left, 1f)
        assertEquals(stageBounds.top, badgeBounds.top, 1f)
        assertDirectTraversal("stage:viewRotated", "cube3d")
    }

    @Test
    fun physicalNetStartsWithoutAStageOverlayOrCertaintyChip() {
        show(store = netPreferences())
        click("followOnMyCube")

        rule.onNodeWithTag("net").assertExists()
        rule.onNodeWithTag("stage:frame").assertDoesNotExist()
        rule.onNodeWithTag("stage:viewRotated").assertDoesNotExist()
        rule.onNodeWithTag("certainty:label").assertDoesNotExist()
    }

    @Test
    fun unsetViewFollowsTheModeAndExplicitChoiceSurvivesModeChangesUntilReset() {
        val store = PreferenceStore()
        val events = mutableListOf<SessionEvent>()
        show(store = store, events = events)
        val cube = rule.onNodeWithTag("cube3d")
        cube.assertContentDescriptionEquals("Cube, White on top, Green in front")
        cube.assert(SemanticsMatcher.expectValue(RenderedArrowKey, RenderedArrow(Notation.format(solution.first()), 1f)))
        assertEquals(
            "Read faces",
            cube
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
                .single()
                .label,
        )
        tag("viewSwitch").assertContentDescriptionEquals("Show the 2D net")

        click("followOnMyCube")
        rule.onNodeWithTag("net").assertExists()
        tag("viewSwitch").assertContentDescriptionEquals("Show the 3D cube")
        assertNull(store.preferences.value.playbackView)
        click("done")
        val before = events.toList()
        click("viewSwitch")
        cube.assertExists()
        assertEquals(PlaybackView.CUBE_3D, store.preferences.value.playbackView)
        assertEquals(before, events)
        assertEquals(1, state.position)
        assertEquals(scrambled.apply(solution.take(1)).toFacelets(), state.renderer.renderedFacelets())
        rule.onNodeWithTag("stage:frame").assertDoesNotExist()
        tag("done").assertExists()
        tag("back").assertExists()

        click("physicalModeSwitch")
        cube.assertExists()
        click("viewSwitch")
        assertEquals(PlaybackView.NET_2D, store.preferences.value.playbackView)
        click("followOnMyCube")
        rule.onNodeWithTag("net").assertExists()
        click("physicalModeSwitch")
        rule.onNodeWithTag("net").assertExists()
        rule.runOnIdle(store::reset)
        cube.assertExists()
        assertNull(store.preferences.value.playbackView)
    }

    @Test
    fun swappingWithQueuedTurnsPreservesTheCommittedStateAndTransport() {
        val moves = listOf(r, u, f, r, u, f, r, u)
        val events = mutableListOf<SessionEvent>()
        val start = CubeState.SOLVED.apply(moves.asReversed().map(Move::inverse))
        val playback = SolutionPlaybackState(session(start, moves), reduceMotion = false, onEvent = { events += it })
        playback.setSpeed(PlaybackSpeed.DOUBLE)
        playback.togglePlay()
        playback.advance(PlaybackSpeed.DOUBLE.stepMillis * 3)
        val committed = start.apply(moves.take(4)).toFacelets()
        val original = playback.renderer

        playback.showView(PlaybackView.NET_2D)
        assertEquals(committed, playback.renderer.renderedFacelets())
        playback.advance(PlaybackSpeed.DOUBLE.stepMillis)
        playback.showView(PlaybackView.CUBE_3D)
        assertEquals(start.apply(moves.take(5)).toFacelets(), playback.renderer.renderedFacelets())
        assertNotEquals(original, playback.renderer)
        assertEquals(5, playback.position)
        assertEquals(PlaybackSpeed.DOUBLE, playback.speed)
        assertTrue(playback.isPlaying)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `it starts at the session's entry with the first Move and its note`() {
        show()
        rule.onNodeWithTag("solutionPlayback").assertExists()
        assertEquals(scrambled.toFacelets(), state.renderer.renderedFacelets())
        tag("counter").assertTextEquals("0 / 3")
        tag("move").assertTextEquals("F'")
        tag("note").assertTextEquals("Turn the Front face counter-clockwise: the front layer turns to the left.")
        tag("back").assertIsNotEnabled()
        tag("forward").assertIsEnabled()
    }

    @Test
    fun `step forward and back move the counter by one, with the current Move's note`() {
        show()
        click("forward")
        tag("counter").assertTextEquals("1 / 3")
        tag("move").assertTextEquals("F'")
        click("forward")
        tag("counter").assertTextEquals("2 / 3")
        tag("move").assertTextEquals("U'")
        tag("note").assertTextEquals("Turn the Up face counter-clockwise: the top row moves right.")
        assertEquals(scrambled.apply(solution.take(2)).toFacelets(), state.renderer.renderedFacelets())
        click("back")
        tag("counter").assertTextEquals("1 / 3")
        tag("move").assertTextEquals("F'")
        assertEquals(scrambled.apply(solution.take(1)).toFacelets(), state.renderer.renderedFacelets())
    }

    @Test
    fun `the final step draws the solved state and disables forward and end`() {
        show()
        repeat(3) { click("forward") }
        tag("counter").assertTextEquals("3 / 3")
        tag("move").assertTextEquals("R'")
        tag("note").assertTextEquals("Turn the Right face counter-clockwise: the right column moves down.")
        assertTrue(state.atEnd)
        assertEquals(CubeState.SOLVED.toFacelets(), state.renderer.renderedFacelets())
        tag("forward").assertIsNotEnabled()
        tag("end").assertIsNotEnabled()
    }

    @Test
    fun `end jumps to the solved state`() {
        show()
        click("end")
        tag("counter").assertTextEquals("3 / 3")
        assertEquals(CubeState.SOLVED.toFacelets(), state.renderer.renderedFacelets())
    }

    @Test
    fun `pause stops where it is and replay snaps to the start and plays again`() {
        show()
        rule.mainClock.autoAdvance = false
        tag("playPause").performClick()
        rule.mainClock.advanceTimeByFrame()
        tag("counter").assertTextEquals("1 / 3")
        assertTrue(state.isPlaying)
        tag("playPause").performClick()
        rule.mainClock.advanceTimeBy(2_000)
        assertFalse(state.isPlaying)
        tag("counter").assertTextEquals("1 / 3")

        rule.mainClock.autoAdvance = true
        click("end")
        tag("counter").assertTextEquals("3 / 3")
        rule.mainClock.autoAdvance = false
        tag("restart").performClick()
        rule.mainClock.advanceTimeByFrame()
        assertTrue(state.isPlaying)
        tag("counter").assertTextEquals("1 / 3")
        assertEquals(scrambled.apply(solution.take(1)).toFacelets(), state.renderer.renderedFacelets())
    }

    @Test
    fun `a new session starts the playback over`() {
        var current by mutableStateOf(session())
        val store = netPreferences()
        rule.setContent {
            CubentiaTheme {
                PreferenceProvider(store) {
                    state = rememberSolutionPlaybackState(current, reduceMotion = true)
                    SolutionPlayback(state, strings, Modifier.fillMaxSize())
                }
            }
        }
        rule.waitForIdle()
        click("forward")
        tag("counter").assertTextEquals("1 / 3")

        val other = CubeState.SOLVED.apply(r)
        current = reduce(current, SessionEvent.SolvePlaybackStarted(other, listOf(r.inverse()), Instant.fromEpochMilliseconds(1))).state
        rule.waitForIdle()
        tag("counter").assertTextEquals("0 / 1")
        tag("move").assertTextEquals("R'")
        assertEquals(other.toFacelets(), state.renderer.renderedFacelets())

        click("forward")
        tag("counter").assertTextEquals("1 / 1")
        current = reduce(current, SessionEvent.SolvePlaybackStarted(other, listOf(r.inverse()), Instant.fromEpochMilliseconds(2))).state
        rule.waitForIdle()
        tag("counter").assertTextEquals("0 / 1")
        tag("move").assertTextEquals("R'")
        assertEquals(other.toFacelets(), state.renderer.renderedFacelets())
    }

    @Test fun physicalModeFollowsTheMovePicturesPreference() {
        val store = netPreferences().apply { update(Preference.MovePictures(false)) }
        show(store = store)
        click("followOnMyCube")
        assertTrue(state.isPhysical)
        tag("strip").assertExists()
        tag("move").assertTextEquals(Notation.format(solution.first()))
        tag("picture").assertDoesNotExist()
        rule.onNodeWithTag("playback:chipPicture:0", useUnmergedTree = true).assertDoesNotExist()
        rule.runOnIdle { store.update(Preference.MovePictures(true)) }
        tag("picture").assertExists()
        rule.onNodeWithTag("playback:chipPicture:0", useUnmergedTree = true).assertExists()
    }

    @Test fun chipAndSliderSnapPlayingSolutionOnTheNet() = assertChipAndSliderSnap(netPreferences())

    @Test fun chipAndSliderSnapPlayingSolutionIn3D() = assertChipAndSliderSnap(PreferenceStore())

    private fun assertChipAndSliderSnap(store: PreferenceStore) {
        show(store = store)
        rule.mainClock.autoAdvance = false
        click("playPause")
        assertTrue(state.isPlaying)
        click("chip:1")
        assertFalse(state.isPlaying)
        assertEquals(2, state.position)
        assertEquals(scrambled.apply(solution.take(2)).toFacelets(), state.renderer.renderedFacelets())
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        tag("chip:1").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Current move"))

        tag("scrub").performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        rule.mainClock.advanceTimeByFrame()
        assertEquals(1, state.position)
        assertFalse(state.isPlaying)
        assertEquals(scrambled.apply(solution.take(1)).toFacelets(), state.renderer.renderedFacelets())
    }

    @Test
    fun `an empty Solution disables the transport and shows no note`() {
        show(session(CubeState.SOLVED, emptyList()))
        listOf("restart", "back", "playPause", "forward", "end").forEach { tag(it).assertIsNotEnabled() }
        tag("counter").assertTextEquals("0 / 0")
        tag("move").assertTextEquals("")
        tag("note").assertDoesNotExist()
        tag("strip").assertDoesNotExist()
        tag("scrub").assertDoesNotExist()
        assertEquals(CubeState.SOLVED.toFacelets(), state.renderer.renderedFacelets())
    }

    @Test
    fun `only a Solve Playback session can be played`() {
        assertThrows(IllegalArgumentException::class.java) { SolutionPlaybackState(SessionState.IDLE, reduceMotion = true) }
    }

    @Test
    fun `tapping follow on cube enters physical mode and each done advances one step with MoveNote`() {
        show()
        tag("followOnMyCube").assertTextEquals("I'm following on my cube")
        click("followOnMyCube")
        tag("done").assertTextEquals("Done")
        tag("strip").assertExists()
        tag("scrub").assertDoesNotExist()
        tag("picture").assertExists()
        repeat(solution.size) { tag("chip:$it").assertHasNoClickAction() }
        tag("chip:0").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Current move"))
        assertTrue(state.isPhysical)
        assertEquals(SyncState.PHYSICAL_PREDICTED, state.session.syncState)
        rule.onNodeWithTag("stage:frame").assertDoesNotExist()

        // First step (0 / 3) awaiting F'
        tag("counter").assertTextEquals("0 / 3")
        tag("move").assertTextEquals("F'")
        tag("note").assertTextEquals("Turn the Front face counter-clockwise: the front layer turns to the left.")
        tag("back").assertIsNotEnabled()
        tag("done").assertIsEnabled()

        // Done advances to step 1 (1 / 3) awaiting U'
        click("done")
        assertEquals(1, state.position)
        tag("chip:1").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Current move"))
        assertEquals(scrambled.apply(solution.take(1)), state.session.expected)
        assertNull(state.session.observed)
        tag("counter").assertTextEquals("1 / 3")
        tag("move").assertTextEquals("U'")
        tag("note").assertTextEquals("Turn the Up face counter-clockwise: the top row moves right.")
        tag("back").assertIsEnabled()
        tag("done").assertIsEnabled()

        // Done advances to step 2 (2 / 3) awaiting R'
        click("done")
        assertEquals(2, state.position)
        assertEquals(scrambled.apply(solution.take(2)), state.session.expected)
        assertNull(state.session.observed)
        tag("counter").assertTextEquals("2 / 3")
        tag("move").assertTextEquals("R'")
        tag("note").assertTextEquals("Turn the Right face counter-clockwise: the right column moves down.")
        tag("back").assertIsEnabled()
        tag("done").assertIsEnabled()
    }

    @Test
    fun `confirming final step says cube should be solved without asserting observed`() {
        show()
        click("followOnMyCube")
        repeat(3) { click("done") }

        assertEquals(3, state.position)
        assertTrue(state.atEnd)
        assertEquals(CubeState.SOLVED, state.session.expected)
        assertNull(state.session.observed)
        assertEquals(SyncState.PHYSICAL_PREDICTED, state.session.syncState)
        rule.onNodeWithTag("stage:frame").assertDoesNotExist()

        tag("counter").assertTextEquals("3 / 3")
        tag("move").assertTextEquals("")
        tag("note").assertDoesNotExist()
        tag("done").assertIsNotEnabled()
        repeat(solution.size) {
            assertFalse(tag("chip:$it").fetchSemanticsNode().config.contains(SemanticsProperties.StateDescription))
        }
        tag("picture").assertDoesNotExist()
        tag("solvedNow").assertTextEquals("Your cube should be solved now.")
        tag("solvedNow").assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        assertEquals(CubeState.SOLVED.toFacelets(), state.renderer.renderedFacelets())
    }

    @Test
    fun `stepping back in physical playback decrements position and redisplays move note`() {
        show()
        click("followOnMyCube")
        click("done")
        tag("counter").assertTextEquals("1 / 3")
        tag("move").assertTextEquals("U'")
        assertEquals(scrambled.apply(solution.take(1)), state.session.expected)

        click("back")
        tag("counter").assertTextEquals("0 / 3")
        tag("move").assertTextEquals("F'")
        tag("note").assertTextEquals("Turn the Front face counter-clockwise: the front layer turns to the left.")
        tag("back").assertIsNotEnabled()
        tag("done").assertIsEnabled()
        assertEquals(scrambled, state.session.expected)

        repeat(3) { click("done") }
        assertEquals(CubeState.SOLVED, state.session.expected)
        tag("solvedNow").assertTextEquals("Your cube should be solved now.")
    }

    @Test
    fun `entering physical mode after virtual progression rewinds position and pauses`() {
        show()
        click("forward")
        assertEquals(1, state.position)

        click("followOnMyCube")
        assertTrue(state.isPhysical)
        assertEquals(0, state.position)
        assertEquals(scrambled, state.session.expected)
        assertFalse(state.isPlaying)
        tag("counter").assertTextEquals("0 / 3")
        tag("move").assertTextEquals("F'")
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp", fontScale = 2.0f)
    fun `tapping the physical mode caption switches between playback controls`() {
        show()

        val control = tag("physicalModeSwitch")
        val caption = rule.onNodeWithText("Physical mode", useUnmergedTree = true)
        control.performScrollTo().assertHeightIsAtLeast(Spacing.touchMin)
        val id = control.fetchSemanticsNode().id
        val switchRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)
        val switchSubtree = hasTestTag("playback:physicalModeSwitch")

        fun assertSingleSwitch(checked: Boolean) {
            control
                .performScrollTo()
                .assertIsDisplayed()
                .assertContentDescriptionEquals("Physical mode")
                .assert(switchRole)
            assertEquals(id, control.fetchSemanticsNode().id)
            rule
                .onAllNodes(
                    hasClickAction() and switchRole and (switchSubtree or hasAnyAncestor(switchSubtree)),
                    useUnmergedTree = true,
                ).assertCountEquals(1)
            rule.runOnIdle {
                val provider = checkNotNull(accessibilityHost.accessibilityNodeProvider)
                val info =
                    AccessibilityNodeInfoCompat.wrap(
                        checkNotNull(provider.createAccessibilityNodeInfo(id)),
                    )
                assertEquals("Physical mode", info.contentDescription.toString())
                assertEquals("switch", info.roleDescription.toString().lowercase())
                assertTrue(info.isClickable)
                assertTrue(info.isCheckable)
                val checkedState =
                    if (checked) AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE else AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE
                assertEquals(checkedState, info.checked)
            }
        }
        control.assertIsOff()
        assertSingleSwitch(checked = false)
        tag("playPause").assertExists()
        tag("followOnMyCube").assertExists()

        caption.performTouchInput { click() }
        control.assertIsOn()
        assertSingleSwitch(checked = true)
        tag("done").assertExists()
        tag("playPause").assertDoesNotExist()

        caption.performTouchInput { click() }
        control.assertIsOff()
        assertSingleSwitch(checked = false)
        tag("done").assertDoesNotExist()
        tag("playPause").assertExists()
        assertEquals(SyncState.VIRTUAL, state.session.syncState)

        control.performTouchInput { click(centerRight - Offset(24.dp.toPx(), 0f)) }
        control.assertIsOn()
        control.performScrollTo().performTouchInput { click(centerRight - Offset(4.dp.toPx(), 0f)) }
        control.assertIsOff()
    }

    @Test
    fun `active autoplay pauses when entering physical mode`() {
        show()
        rule.mainClock.autoAdvance = false
        tag("playPause").performClick()
        rule.mainClock.advanceTimeByFrame()
        assertTrue(state.isPlaying)

        tag("followOnMyCube").performClick()
        rule.mainClock.advanceTimeByFrame()
        assertFalse(state.isPlaying)
        assertTrue(state.isPhysical)
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun `switching back to virtual restores virtual state and note`() {
        show()
        click("followOnMyCube")
        click("done")
        assertTrue(state.isPhysical)

        tag("physicalModeSwitch").assertContentDescriptionEquals("Physical mode")
        click("physicalModeSwitch")
        assertFalse(state.isPhysical)
        assertEquals(SyncState.VIRTUAL, state.session.syncState)
        assertEquals(state.session.expected, state.session.virtual)
        assertNull(state.session.observed)
        tag("restoreNote").assertTextEquals("The on-screen cube now matches what we expected on yours.")
        tag("playPause").assertExists()
    }

    @Test
    fun `empty solution in physical mode displays solved now notice without asserting observed`() {
        show(session(CubeState.SOLVED, emptyList()))
        click("followOnMyCube")
        assertTrue(state.isPhysical)
        assertTrue(state.atEnd)
        tag("counter").assertTextEquals("0 / 0")
        tag("move").assertTextEquals("")
        tag("note").assertDoesNotExist()
        tag("done").assertIsNotEnabled()
        tag("solvedNow").assertTextEquals("Your cube should be solved now.")
        assertNull(state.session.observed)
        assertEquals(SyncState.PHYSICAL_PREDICTED, state.session.syncState)
    }

    @Test
    fun `re-entering physical follow after confirmed progress keeps position and expected aligned`() {
        show()
        click("followOnMyCube")
        assertTrue(state.isPhysical)
        assertEquals(0, state.position)
        assertEquals(scrambled, state.session.expected)

        // Done x 2 (N = 2)
        click("done")
        assertEquals(1, state.position)
        assertEquals(scrambled.apply(solution.take(1)), state.session.expected)

        click("done")
        assertEquals(2, state.position)
        assertEquals(scrambled.apply(solution.take(2)), state.session.expected)

        // Switch to virtual
        click("physicalModeSwitch")
        assertFalse(state.isPhysical)
        assertEquals(2, state.position)
        assertEquals(scrambled.apply(solution.take(2)), state.session.expected)

        // Follow again: should keep position and expected aligned (no rewinding to 0)
        click("followOnMyCube")
        assertTrue(state.isPhysical)
        assertEquals(2, state.position)
        assertEquals(scrambled.apply(solution.take(2)), state.session.expected)
        tag("counter").assertTextEquals("2 / 3")
        tag("move").assertTextEquals("R'")

        // Confirm final move to reach solved
        click("done")
        assertEquals(3, state.position)
        assertTrue(state.atEnd)
        assertEquals(CubeState.SOLVED, state.session.expected)
        tag("solvedNow").assertTextEquals("Your cube should be solved now.")
        assertEquals(CubeState.SOLVED.toFacelets(), state.renderer.renderedFacelets())
    }

    @Test
    fun `re-entering physical follow after virtual scrub re-aligns position to expected`() {
        show()
        click("followOnMyCube")
        click("done")
        assertEquals(1, state.position)
        assertEquals(scrambled.apply(solution.take(1)), state.session.expected)

        click("physicalModeSwitch")
        assertFalse(state.isPhysical)

        // User scrubs in virtual mode
        click("back")
        assertEquals(0, state.position)

        // Follow again: re-aligns playback position to expected (1)
        click("followOnMyCube")
        assertTrue(state.isPhysical)
        assertEquals(1, state.position)
        assertEquals(scrambled.apply(solution.take(1)), state.session.expected)
        tag("counter").assertTextEquals("1 / 3")
        tag("move").assertTextEquals("U'")
    }

    @Test
    fun physicalStepBackStopsAtHostUndoBarrier() {
        show()
        click("followOnMyCube")
        click("done")
        click("physicalModeSwitch")
        click("followOnMyCube")
        tag("back").assertIsNotEnabled()
        rule.runOnIdle {
            assertFalse(state.session.history.canUndo)
            assertFalse(state.canStepBack)
            var dispatched = false
            state.onEvent = { dispatched = true }
            state.stepBack()
            assertEquals(1, state.position)
            assertFalse(dispatched)
        }
    }

    @Test
    fun aDoubleBackBeforeTheHostAcknowledgesCannotCrossTheUndoBarrier() {
        show()
        click("followOnMyCube")
        click("done")
        click("physicalModeSwitch")
        click("followOnMyCube")
        rule.runOnIdle {
            // A delayed host: events queue up and only reach the reducer when acknowledged.
            val queued = mutableListOf<SessionEvent>()
            val delayed = SolutionPlaybackState(state.session, reduceMotion = true, onEvent = { queued += it })

            fun acknowledge() {
                var host = delayed.session
                queued.forEach { host = reduce(host, it).state }
                queued.clear()
                delayed.updateSession(host)
            }
            assertEquals(1, delayed.position)
            assertFalse(delayed.session.history.canUndo)

            delayed.confirmStep()
            acknowledge()
            assertEquals(2, delayed.position)
            assertTrue(delayed.canStepBack)

            delayed.stepBack()
            assertFalse(delayed.canStepBack)
            delayed.stepBack()
            assertEquals(1, delayed.position)
            assertEquals(1, queued.size)

            acknowledge()
            assertEquals(1, delayed.position)
            assertEquals(scrambled.apply(solution.take(1)), delayed.session.expected)
            assertFalse(delayed.canStepBack)
        }
    }

    @Test
    fun aStateRebuiltMidFollowStartsAtTheHostExpectedStep() {
        show()
        click("followOnMyCube")
        click("done")
        click("done")
        rule.runOnIdle {
            val rebuilt = SolutionPlaybackState(state.session, reduceMotion = true)
            assertTrue(rebuilt.isPhysical)
            assertEquals(2, rebuilt.position)
            assertEquals(solution[2], rebuilt.currentMove)
            // Drawn at the Expected State on construction, before any frame drains a queue.
            assertEquals(state.session.expected.toFacelets(), rebuilt.renderer.renderedFacelets())
            val rebuilt3D = SolutionPlaybackState(state.session, reduceMotion = true, initialView = PlaybackView.CUBE_3D)
            assertEquals(PlaybackView.CUBE_3D, rebuilt3D.view)
            assertEquals(state.session.expected.toFacelets(), rebuilt3D.renderer.renderedFacelets())
        }
    }

    // An Algorithm practice from solved (Story 14.2): set-up U' R' then the Algorithm R U, so steps 1 and 3 hold the same
    // cube and the end is the start.
    private val practice: List<Move> = listOf(u.inverse(), r.inverse(), r, u)

    @Test
    fun aPracticeStateRebuiltMidAlgorithmDoesNotJumpBackIntoTheSetUp() {
        show(session(CubeState.SOLVED, practice))
        click("followOnMyCube")
        click("done")
        click("done")
        click("done")
        rule.runOnIdle {
            assertEquals(3, state.position)
            val rebuilt = SolutionPlaybackState(state.session, reduceMotion = true)
            assertEquals(3, rebuilt.position)
            assertEquals(u, rebuilt.currentMove)
        }
        click("done")
        rule.runOnIdle {
            assertTrue(state.atEnd)
            val rebuilt = SolutionPlaybackState(state.session, reduceMotion = true)
            assertEquals(4, rebuilt.position)
            assertTrue(rebuilt.atEnd)
        }
    }

    @Test
    fun aPracticeStateBuiltPhysicalAtTheStartBeginsAtStepOne() {
        val physical =
            reduce(
                session(CubeState.SOLVED, practice),
                SessionEvent.ModeSwitched(CubeMode.PHYSICAL, Instant.fromEpochMilliseconds(1)),
            ).state
        val built = SolutionPlaybackState(physical, reduceMotion = true)
        assertTrue(built.isPhysical)
        assertEquals(0, built.position)
        assertEquals(u.inverse(), built.currentMove)
    }

    @Test
    fun followingAgainAfterLeavingPhysicalMidAlgorithmResumesWhereTheLearnerLeft() {
        show(session(CubeState.SOLVED, practice))
        click("followOnMyCube")
        click("done")
        click("done")
        click("done")
        click("physicalModeSwitch")
        click("followOnMyCube")
        rule.runOnIdle {
            assertTrue(state.isPhysical)
            assertEquals(3, state.position)
            assertEquals(u, state.currentMove)
        }
    }

    @Test
    fun aPracticeStateRebuiltRightAfterFollowingAgainKeepsTheSavedPosition() {
        show(session(CubeState.SOLVED, practice))
        click("followOnMyCube")
        click("done")
        click("done")
        click("done")
        click("physicalModeSwitch")
        rule.runOnIdle {
            // Rebuilt in virtual mode (recreation) with the saved hint, then following on the cube again.
            val virtual = SolutionPlaybackState(state.session, reduceMotion = true, leftPhysicalAt = 3)
            virtual.followOnMyCube()
            assertEquals(3, virtual.position)
        }
        click("followOnMyCube")
        rule.runOnIdle {
            assertTrue(
                state.session.history.done
                    .isEmpty(),
            )
            // Rebuilt physical before the next Done: the hint carried through recreation decides between steps 1 and 3.
            val rebuilt = SolutionPlaybackState(state.session, reduceMotion = true, leftPhysicalAt = 3)
            assertTrue(rebuilt.isPhysical)
            assertEquals(3, rebuilt.position)
            assertEquals(practice[3], rebuilt.currentMove)
        }
    }

    @Test
    fun theLeftPhysicalPositionSurvivesStateRestoration() {
        val restoration =
            androidx.compose.ui.test.junit4
                .StateRestorationTester(rule)
        val host = SessionHost(TickingClock(), Dispatchers.Unconfined)
        runBlocking { host.dispatch { SessionEvent.SolvePlaybackStarted(CubeState.SOLVED, practice, it) } }
        restoration.setContent {
            val current by host.state.collectAsState()
            CubentiaTheme {
                PreferenceProvider(netPreferences()) {
                    state =
                        rememberSolutionPlaybackState(current, reduceMotion = true, onEvent = { event ->
                            runBlocking { host.dispatch { event } }
                        })
                    SolutionPlayback(state, strings, Modifier.fillMaxSize())
                }
            }
        }
        click("followOnMyCube")
        click("done")
        click("done")
        click("done")
        click("physicalModeSwitch")
        click("followOnMyCube")
        restoration.emulateSavedInstanceStateRestore()
        rule.runOnIdle {
            assertTrue(state.isPhysical)
            assertEquals(3, state.position)
            assertEquals(practice[3], state.currentMove)
        }
    }

    @Test
    fun aRestoredStateAfterLeavingAndFollowingAgainDoesNotJumpBackIntoTheSetUp() {
        val restoration =
            androidx.compose.ui.test.junit4
                .StateRestorationTester(rule)
        val host = SessionHost(TickingClock(), Dispatchers.Unconfined)
        runBlocking { host.dispatch { SessionEvent.SolvePlaybackStarted(CubeState.SOLVED, practice, it) } }
        restoration.setContent {
            val current by host.state.collectAsState()
            CubentiaTheme {
                PreferenceProvider(netPreferences()) {
                    state =
                        rememberSolutionPlaybackState(current, reduceMotion = true, onEvent = { event ->
                            runBlocking { host.dispatch { event } }
                        })
                    SolutionPlayback(state, strings, Modifier.fillMaxSize())
                }
            }
        }
        // Left at step 1 (in the set-up), followed again, then two Dones reach step 3: the same cube as step 1.
        click("followOnMyCube")
        click("done")
        click("physicalModeSwitch")
        click("followOnMyCube")
        click("done")
        click("done")
        rule.runOnIdle { assertEquals(3, state.position) }
        restoration.emulateSavedInstanceStateRestore()
        rule.runOnIdle {
            assertTrue(state.isPhysical)
            assertEquals(3, state.position)
            assertEquals(practice[3], state.currentMove)
        }
    }

    @Test
    fun aStateRebuiltAfterReturningToVirtualStillPlaysFromTheSolutionStart() {
        show()
        click("followOnMyCube")
        click("done")
        click("done")
        click("physicalModeSwitch")
        rule.runOnIdle {
            assertNotEquals(scrambled, state.session.entry)
            val rebuilt = SolutionPlaybackState(state.session, reduceMotion = true)
            assertFalse(rebuilt.isPhysical)
            assertEquals(0, rebuilt.position)
            assertEquals(scrambled.toFacelets(), rebuilt.renderer.renderedFacelets())
        }
    }

    @Test
    fun solutionLengthIsShownBeforeSteppingAndUpdatesWithTheSolution() {
        val moves = List(13) { listOf(r, u, f)[it % 3] }
        var current by mutableStateOf(session(CubeState.SOLVED.apply(moves.asReversed().map { it.inverse() }), moves))
        val store = netPreferences()
        rule.setContent {
            CubentiaTheme { PreferenceProvider(store) { SolvePlaybackScreen(current, strings, {}, {}, {}) } }
        }

        val length = rule.onNodeWithTag("solvePlayback:length")
        length.assertTextEquals("13 moves")
        tag("counter").assertTextEquals("0 / 13")

        // The header is the Solution's length, not the moves left.
        click("forward")
        tag("counter").assertTextEquals("1 / 13")
        length.assertTextEquals("13 moves")

        rule.runOnIdle { current = session(CubeState.SOLVED.apply(r), listOf(r.inverse())) }
        length.assertTextEquals("1 move")

        rule.runOnIdle { current = session(CubeState.SOLVED, emptyList()) }
        length.assertTextEquals("0 moves")
    }

    @Test
    @Config(qualifiers = "w320dp-h800dp", fontScale = 2.0f)
    fun lengthHeaderKeepsAnEndMarginOnANarrowPhoneAtLargeFontScale() {
        val moves = List(13) { listOf(r, u, f)[it % 3] }
        val current = session(CubeState.SOLVED.apply(moves.asReversed().map { it.inverse() }), moves)
        val store = netPreferences()
        rule.setContent {
            CubentiaTheme { PreferenceProvider(store) { SolvePlaybackScreen(current, strings, {}, {}, {}) } }
        }
        val screen = rule.onNodeWithTag("solvePlayback:screen").fetchSemanticsNode()
        val length = rule.onNodeWithTag("solvePlayback:length").fetchSemanticsNode()
        val margin = 16f * length.layoutInfo.density.density
        assertTrue(
            "length right ${length.boundsInRoot.right} vs screen ${screen.boundsInRoot.right}",
            length.boundsInRoot.right <= screen.boundsInRoot.right - margin + 0.5f,
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp", fontScale = 2.0f)
    fun lengthAndProminentCounterFitInBothPlaybackModesAtLargeFontScale() = assertLargeFontLayout(darkTheme = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp", fontScale = 2.0f)
    fun lengthAndProminentCounterFitInBothPlaybackModesAtLargeFontScaleInDarkTheme() = assertLargeFontLayout(darkTheme = true)

    private fun assertLargeFontLayout(darkTheme: Boolean) {
        val moves = List(13) { listOf(r, u, f)[it % 3] }
        var current by mutableStateOf(session(CubeState.SOLVED.apply(moves.asReversed().map { it.inverse() }), moves))
        val store = netPreferences().apply { update(Preference.MovePictures(true)) }
        var notationSize = TextUnit.Unspecified
        rule.setContent {
            CubentiaTheme(darkTheme = darkTheme) {
                notationSize = CubentiaTheme.textStyles.notation.fontSize
                PreferenceProvider(store) {
                    SolvePlaybackScreen(current, strings, { current = reduce(current, it).state }, {}, {})
                }
            }
        }
        val ink = if (darkTheme) DarkTokens.inkPrimary else LightTokens.inkPrimary

        val screen = rule.onNodeWithTag("solvePlayback:screen").fetchSemanticsNode().boundsInRoot
        val length = rule.onNodeWithTag("solvePlayback:length")
        val close = rule.onNodeWithTag("solvePlayback:close")
        repeat(2) { mode ->
            if (mode == 0) repeat(10) { click("forward") }
            length.assertTextEquals("13 moves")
            assertTextFits(length, textLayout(length))
            assertEquals(ink, textLayout(length).layoutInput.style.color)
            assertFalse(length.fetchSemanticsNode().boundsInRoot.overlaps(close.fetchSemanticsNode().boundsInRoot))
            assertWithin(screen, length)

            val counter = tag("counter")
            counter.assertTextEquals(if (mode == 0) "10 / 13" else "0 / 13")
            val layout = textLayout(counter)
            assertTextFits(counter, layout)
            assertWithin(screen, counter)
            assertWithin(screen, tag("move"))
            assertFalse(counter.fetchSemanticsNode().boundsInRoot.overlaps(tag("move").fetchSemanticsNode().boundsInRoot))
            assertEquals(notationSize, layout.layoutInput.style.fontSize)
            assertEquals(ink, layout.layoutInput.style.color)
            assertEquals("tnum", layout.layoutInput.style.fontFeatureSettings)

            if (mode == 0) {
                click("followOnMyCube")
                tag("done").assertExists()
            }
        }
    }

    /** The node's unclipped bounds lie inside [screen] horizontally, so no parent clips its text. */
    private fun assertWithin(
        screen: androidx.compose.ui.geometry.Rect,
        node: SemanticsNodeInteraction,
    ) {
        val bounds = node.getUnclippedBoundsInRoot()
        val density =
            node
                .fetchSemanticsNode()
                .layoutInfo.density.density
        assertTrue(bounds.left.value * density >= screen.left - 1f && bounds.right.value * density <= screen.right + 1f)
    }

    private fun assertTextFits(
        node: SemanticsNodeInteraction,
        layout: TextLayoutResult,
    ) {
        assertFalse(layout.didOverflowHeight)
        // The semantics action can rebuild the paragraph at max width. Check its lines against the measured node.
        val width = node.fetchSemanticsNode().size.width
        for (line in 0 until layout.lineCount) {
            assertFalse(layout.isLineEllipsized(line))
            assertTrue(layout.getLineRight(line) - layout.getLineLeft(line) <= width + 1f)
        }
    }

    private fun textLayout(node: SemanticsNodeInteraction): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    @Test fun netFitsPhone() = assertNetFits()

    @Test
    @Config(qualifiers = "w411dp-h480dp")
    fun netFitsShortPhone() = assertNetFits()

    @Test
    @Config(qualifiers = "w600dp-h240dp", fontScale = 2.0f)
    fun aVeryShortSolveScreenKeepsTheCubeAndCanScrollToThePhysicalSwitch() {
        var current by mutableStateOf(session())
        val store = netPreferences()
        rule.setContent {
            CubentiaTheme {
                PreferenceProvider(store) {
                    SolvePlaybackScreen(current, strings, { current = reduce(current, it).state }, {}, {})
                }
            }
        }

        val cube = rule.onNodeWithTag("net")
        val switch = tag("physicalModeSwitch")
        val caption = rule.onNodeWithText("Physical mode", useUnmergedTree = true)
        cube.assertIsDisplayed()
        switch.performScrollTo().assertIsOff().assertHeightIsAtLeast(Spacing.touchMin)
        val switchId = switch.fetchSemanticsNode().id
        caption.performTouchInput { click() }

        cube.assertIsDisplayed()
        switch.performScrollTo().assertIsOn().assertHeightIsAtLeast(Spacing.touchMin)
        assertEquals(switchId, switch.fetchSemanticsNode().id)
        caption.performTouchInput { click() }

        cube.assertIsDisplayed()
        switch.performScrollTo().assertIsOff()
        assertEquals(switchId, switch.fetchSemanticsNode().id)
    }

    private fun assertNetFits() {
        val store = netPreferences()
        rule.setContent {
            CubentiaTheme { PreferenceProvider(store) { SolvePlaybackScreen(session(), strings, {}, {}, {}) } }
        }
        val netNode = rule.onNodeWithTag("net").fetchSemanticsNode()
        val origin = netNode.positionInRoot
        val net =
            androidx.compose.ui.geometry.Rect(
                origin,
                androidx.compose.ui.geometry
                    .Size(netNode.size.width.toFloat(), netNode.size.height.toFloat()),
            )
        val parent = rule.onNodeWithTag("solutionPlayback").fetchSemanticsNode().boundsInRoot
        assertTrue(net.width > 0 && net.height > 0)
        assertTrue(net.left >= parent.left && net.right <= parent.right && net.top >= parent.top && net.bottom <= parent.bottom)
        tag("back").assertIsNotEnabled()
        tag("playPause").assertIsEnabled()
        tag("forward").assertIsEnabled()
        val note = tag("note").fetchSemanticsNode()
        assertTrue(note.boundsInRoot.left >= 16 * note.layoutInfo.density.density)
    }

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun darkPlaybackPaintsThemeSurface() {
        // Keep the screenshot on one Compose window; the 3D SurfaceView takes Robolectric's multi-window path.
        val store = netPreferences()
        rule.setContent {
            CubentiaTheme(darkTheme = true) {
                PreferenceProvider(store) { SolvePlaybackScreen(session(), strings, {}, {}, {}) }
            }
        }
        val pixels = rule.onNodeWithTag("solvePlayback:screen").captureToImage().toPixelMap()
        assertEquals(DarkTokens.surfaceBase, pixels[0, 0])
        val length = rule.onNodeWithTag("solvePlayback:length")
        assertEquals(DarkTokens.inkPrimary, textLayout(length).layoutInput.style.color)
        tag("physicalModeSwitch").performScrollTo().assertIsOff().assertUncheckedPhysicalModeContrast()
    }

    @Test fun physicalPlaybackNoteHasStandardMargin() {
        show()
        click("followOnMyCube")
        val note = tag("note").fetchSemanticsNode()
        assertTrue(note.boundsInRoot.left >= 16 * note.layoutInfo.density.density)
    }

    @Test fun transportColorsReflectEnabledStateAtStart() {
        show()
        listOf(
            "back" to dev.cubentia.app.ui.theme.LightTokens.inkDisabled,
            "playPause" to dev.cubentia.app.ui.theme.LightTokens.inkPrimary,
            "forward" to dev.cubentia.app.ui.theme.LightTokens.inkPrimary,
        ).forEach { (name, color) ->
            val texts =
                rule
                    .onAllNodes(
                        androidx.compose.ui.test
                            .hasAnyAncestor(
                                androidx.compose.ui.test
                                    .hasTestTag("playback:$name"),
                            ) and
                            SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult),
                        useUnmergedTree = true,
                    ).fetchSemanticsNodes()
            assertTrue(texts.isNotEmpty())
            texts.forEach { node ->
                val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                node.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
                assertEquals(
                    color,
                    results
                        .single()
                        .layoutInput.style.color,
                )
            }
        }
    }

    @Test fun quickCheckResultsAtANormalPlaybackStep() = checkPlaybackResults(atEnd = false)

    @Test fun quickCheckResultsAtPlaybackCompletion() = checkPlaybackResults(atEnd = true)

    private fun checkPlaybackResults(atEnd: Boolean) {
        val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        val host = SessionHost(TickingClock(), Dispatchers.Unconfined)
        val events = mutableListOf<SessionEvent>()
        val requests = mutableListOf<Boolean>()
        var uses = 0
        runBlocking { host.dispatch { SessionEvent.SolvePlaybackStarted(scrambled, solution, it, bundle.tutorConfig) } }
        rule.setContent {
            val current by host.state.collectAsState()
            CubentiaTheme {
                PreferenceProvider(netPreferences()) {
                    SolvePlaybackScreen(
                        current,
                        strings,
                        onClose = {},
                        onLearn = {},
                        onEvent = { event ->
                            events += event
                            runBlocking { host.dispatch { event } }
                        },
                        quickCheck = QuickCheckCapture {},
                        requestQuickCheck = { full ->
                            requests += full
                            host.dispatch { SessionEvent.QuickCheckRequested(at = it, fullScan = full) }
                        },
                        onUseMyCube = { uses++ },
                    )
                }
            }
        }
        click("followOnMyCube")
        repeat(if (atEnd) solution.size else 1) { click("done") }
        val expected = host.state.value.expected
        assertEquals(atEnd, expected == CubeState.SOLVED)
        val actual = expected.apply(r)

        fun deliver(observation: PhysicalObservation) {
            val pending = checkNotNull(host.state.value.pendingQuickCheck)
            runBlocking { host.dispatch { SessionEvent.QuickCheckObserved(pending.effectId, pending.revision, observation, it) } }
            rule.waitForIdle()
        }

        fun observe(observation: PhysicalObservation) {
            click("quickCheck")
            assertFalse(requests.last())
            deliver(observation)
        }

        rule.onNodeWithTag("quickCheck:result").assertDoesNotExist()
        for (unreadable in listOf(PhysicalObservation.Partial(emptyMap()), PhysicalObservation.Partial(mapOf(Face.U to emptyList())))) {
            observe(PhysicalObservation.Full(expected))
            rule.assertQuickCheckResult("VERIFIED", "Verified")
            tag("undo").assertDoesNotExist()
            tag("scanAll").assertDoesNotExist()
            tag("useMyCube").assertDoesNotExist()
            observe(unreadable)
            rule.assertQuickCheckResult("EXPECTED", "Unknown", "I can't tell what changed.")
            tag("undo").assertDoesNotExist()
            tag("scanAll").assertDoesNotExist()
            tag("useMyCube").assertDoesNotExist()
        }
        observe(quickCheckPartial(actual))
        rule.assertQuickCheckResult("EXPECTED", "Likely", "That turn probably moved something else.")
        rule.onNodeWithText("Candidate: R").assertExists()
        rule.onNodeWithText("Try again").assertDoesNotExist()
        tag("undo").assertIsEnabled()
        tag("useMyCube").assertDoesNotExist()
        // An unreadable result in a mismatch replaces the Likely result but keeps the mismatch offers.
        observe(PhysicalObservation.Partial(emptyMap()))
        rule.assertQuickCheckResult("EXPECTED", "Unknown", "I can't tell what changed.")
        rule.onNodeWithText("Candidate: R").assertDoesNotExist()
        tag("undo").assertIsEnabled()
        tag("scanAll").assertExists()
        observe(quickCheckPartial(actual))
        rule.assertQuickCheckResult("EXPECTED", "Likely", "That turn probably moved something else.")
        click("scanAll")
        assertTrue(requests.last())
        assertEquals(
            Face.entries.toSet(),
            host.state.value.pendingQuickCheck!!
                .faces,
        )

        deliver(PhysicalObservation.Full(actual))
        rule.assertQuickCheckResult("EXPECTED", "Verified")
        rule.onNodeWithText("Try again").assertDoesNotExist()
        tag("scanAll").assertDoesNotExist()
        tag("useMyCube").assertExists()
        // An Unknown check after the mismatch takes the re-solve away until a known result (GH #508).
        observe(PhysicalObservation.Partial(emptyMap()))
        rule.assertQuickCheckResult("EXPECTED", "Unknown", "I can't tell what changed.")
        tag("useMyCube").assertDoesNotExist()
        tag("undo").assertIsEnabled()
        observe(PhysicalObservation.Full(actual))
        click("useMyCube")
        assertEquals(1, uses)
        click("undo")
        assertTrue(events.last() is SessionEvent.Undo)
        rule.onNodeWithTag("quickCheck:result").assertDoesNotExist()
    }

    @Test fun physicalPlaybackOffersQuickCheckAtEveryStepAndShowsEvidence() {
        val host = SessionHost(TickingClock(), Dispatchers.Unconfined)
        val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        runBlocking {
            host.dispatch { SessionEvent.SolvePlaybackStarted(scrambled, solution, it, bundle.tutorConfig) }
            host.dispatch { SessionEvent.ModeSwitched(CubeMode.PHYSICAL, it) }
            host.dispatch { SessionEvent.PhysicalConfirmed(null, it) }
        }
        val store = PreferenceStore()
        var requests = 0
        rule.setContent {
            val current by host.state.collectAsState()
            CubentiaTheme {
                PreferenceProvider(store) {
                    SolvePlaybackScreen(
                        current,
                        strings,
                        onEvent = { event ->
                            runBlocking { host.dispatch { event } }
                        },
                        onClose = {},
                        onLearn = {},
                        quickCheck =
                            dev.cubentia.app.scan
                                .QuickCheckCapture {},
                        requestQuickCheck = { requests++ },
                    )
                }
            }
        }
        rule.onNodeWithTag("net").assertExists()
        tag("quickCheck").performClick()
        assertEquals(1, requests)
        runBlocking {
            val pending = host.dispatch { SessionEvent.QuickCheckRequested(at = it, fullScan = true) }.state.pendingQuickCheck!!
            host.dispatch {
                SessionEvent.QuickCheckObserved(
                    pending.effectId,
                    pending.revision,
                    PhysicalObservation
                        .Full(scrambled),
                    it,
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("stage:frame").assertDoesNotExist()
        rule.onNodeWithTag("certainty:label").assertTextEquals("Verified")
        tag("viewSwitch").performClick()
        rule.onNodeWithTag("cube3d").assertExists()
        rule.onNodeWithTag("stage:frame").assertDoesNotExist()
        rule.onNodeWithTag("certainty:label").assertTextEquals("Verified")
        tag("quickCheck").assertExists()
        tag("done").performClick()
        rule.waitForIdle()
        tag("quickCheck").assertExists()
        rule.onNodeWithTag("stage:frame").assertDoesNotExist()
        rule.onNodeWithTag("certainty:label").assertDoesNotExist()
        tag("viewSwitch").performClick()
        rule.onNodeWithTag("net").assertExists()
        rule.onNodeWithTag("stage:frame").assertDoesNotExist()
        rule.onNodeWithTag("certainty:label").assertDoesNotExist()
    }

    // #298: the Quick Check icon is highlighted at segment ends, the last step, and after a mismatch until the next Done.

    private fun assertQuickCheckHighlighted(highlighted: Boolean) {
        tag("quickCheck")
            .assertExists()
            .assertContentDescriptionEquals("Quick Check")
            .assert(SemanticsMatcher.expectValue(dev.cubentia.app.ui.lesson.QuickCheckHighlightedKey, highlighted))
    }

    @Test
    fun physicalQuickCheckIsHighlightedAtSegmentEndsTheLastStepAndAfterAMismatchUntilTheNextDone() {
        val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        val start = CubeState.SOLVED.apply(r, u, f, r)
        val moves: List<Move> = listOf(r.inverse(), f.inverse(), u.inverse(), r.inverse())
        val host = SessionHost(TickingClock(), Dispatchers.Unconfined)
        runBlocking { host.dispatch { SessionEvent.SolvePlaybackStarted(start, moves, it, bundle.tutorConfig) } }
        val labels = SegmentLabels(moves, listOf(1, 4), listOf(null, null))
        var requests = 0
        rule.setContent {
            val current by host.state.collectAsState()
            CubentiaTheme {
                PreferenceProvider(netPreferences()) {
                    state =
                        rememberSolutionPlaybackState(current, reduceMotion = true, onEvent = { event ->
                            runBlocking { host.dispatch { event } }
                        })
                    SolutionPlayback(
                        state,
                        strings,
                        Modifier.fillMaxSize(),
                        quickCheck =
                            dev.cubentia.app.scan
                                .QuickCheckCapture {},
                        requestQuickCheck = { requests++ },
                        segments = labels,
                    )
                }
            }
        }
        rule.waitForIdle()
        click("followOnMyCube")
        rule.waitUntil(5_000) { host.state.value.isPhysical }
        rule.waitForIdle()

        fun observe(cube: CubeState) {
            runBlocking {
                val pending = host.dispatch { SessionEvent.QuickCheckRequested(at = it, fullScan = true) }.state.pendingQuickCheck!!
                host.dispatch { SessionEvent.QuickCheckObserved(pending.effectId, pending.revision, PhysicalObservation.Full(cube), it) }
            }
            rule.waitForIdle()
        }

        // The start is never a boundary.
        assertQuickCheckHighlighted(false)
        click("quickCheck")
        assertEquals(1, requests)
        // The end of the first segment.
        click("done")
        assertEquals(1, state.position)
        assertQuickCheckHighlighted(true)
        // Mid-segment.
        click("done")
        assertEquals(2, state.position)
        assertQuickCheckHighlighted(false)
        // A mismatch highlights it; a Quick Check that matches after all resolves it without a Done, so it stays.
        val expected = host.state.value.expected
        observe(expected.apply(u))
        assertEquals(SyncState.PHYSICAL_MISMATCH, host.state.value.syncState)
        assertQuickCheckHighlighted(true)
        observe(expected)
        assertNotEquals(SyncState.PHYSICAL_MISMATCH, host.state.value.syncState)
        assertQuickCheckHighlighted(true)
        // The next Done lands mid-segment: plain.
        click("done")
        assertEquals(3, state.position)
        assertQuickCheckHighlighted(false)
        // Back after a mismatch keeps the highlight too.
        observe(
            host.state.value.expected
                .apply(u),
        )
        assertEquals(SyncState.PHYSICAL_MISMATCH, host.state.value.syncState)
        click("back")
        rule.waitUntil(5_000) { host.state.value.syncState != SyncState.PHYSICAL_MISMATCH }
        rule.waitForIdle()
        assertEquals(2, state.position)
        assertQuickCheckHighlighted(true)
        click("done")
        assertEquals(3, state.position)
        assertQuickCheckHighlighted(false)
        // The last step.
        click("done")
        assertEquals(4, state.position)
        assertQuickCheckHighlighted(true)
    }

    // GH #557: a *Done* the host does not apply keeps the after-mismatch highlight.
    @Test
    fun theAfterMismatchHighlightStaysUntilADoneIsApplied() {
        val host = SessionHost(TickingClock(), Dispatchers.Unconfined)
        val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        runBlocking {
            host.dispatch { SessionEvent.SolvePlaybackStarted(scrambled, solution, it, bundle.tutorConfig) }
            host.dispatch { SessionEvent.ModeSwitched(CubeMode.PHYSICAL, it) }
        }
        var apply = true
        rule.setContent {
            val current by host.state.collectAsState()
            CubentiaTheme {
                PreferenceProvider(netPreferences()) {
                    state =
                        rememberSolutionPlaybackState(current, reduceMotion = true, onEvent = { event ->
                            if (apply) runBlocking { host.dispatch { event } }
                        })
                    SolutionPlayback(
                        state,
                        strings,
                        Modifier.fillMaxSize(),
                        quickCheck =
                            dev.cubentia.app.scan
                                .QuickCheckCapture {},
                    )
                }
            }
        }
        rule.waitForIdle()

        fun observe(cube: CubeState) {
            runBlocking {
                val pending = host.dispatch { SessionEvent.QuickCheckRequested(at = it, fullScan = true) }.state.pendingQuickCheck!!
                host.dispatch { SessionEvent.QuickCheckObserved(pending.effectId, pending.revision, PhysicalObservation.Full(cube), it) }
            }
            rule.waitForIdle()
        }

        val expected = host.state.value.expected
        observe(expected.apply(u))
        observe(expected)
        assertQuickCheckHighlighted(true)
        apply = false
        click("done")
        assertQuickCheckHighlighted(true)
        apply = true
        rule.runOnIdle { state.stepBack() }
        rule.waitForIdle()
        click("done")
        assertQuickCheckHighlighted(false)
    }

    @Test
    fun thePlaybackQuickCheckControlsAreDisabledWhileACaptureIsPending() {
        val host = SessionHost(TickingClock(), Dispatchers.Unconfined)
        val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        runBlocking {
            host.dispatch { SessionEvent.SolvePlaybackStarted(scrambled, solution, it, bundle.tutorConfig) }
            host.dispatch { SessionEvent.ModeSwitched(CubeMode.PHYSICAL, it) }
        }
        rule.setContent {
            val current by host.state.collectAsState()
            CubentiaTheme {
                PreferenceProvider(netPreferences()) {
                    state = rememberSolutionPlaybackState(current, reduceMotion = true)
                    SolutionPlayback(
                        state,
                        strings,
                        Modifier.fillMaxSize(),
                        quickCheck =
                            dev.cubentia.app.scan
                                .QuickCheckCapture {},
                    )
                }
            }
        }
        rule.waitForIdle()

        fun request() =
            runBlocking { host.dispatch { SessionEvent.QuickCheckRequested(at = it, fullScan = true) } }.state.pendingQuickCheck!!
        // A mismatch seen on some faces offers *Scan all 6 faces*.
        val first = request()
        runBlocking {
            host.dispatch {
                SessionEvent.QuickCheckObserved(
                    first.effectId,
                    first.revision,
                    quickCheckPartial(
                        host.state.value.expected
                            .apply(r),
                    ),
                    it,
                )
            }
        }
        rule.waitForIdle()
        tag("quickCheck").assertIsEnabled()
        tag("scanAll").assertIsEnabled()
        val pending = request()
        rule.waitForIdle()
        tag("quickCheck").assertIsNotEnabled()
        tag("scanAll").assertIsNotEnabled()
        runBlocking { host.dispatch { SessionEvent.QuickCheckCancelled(pending.effectId, it) } }
        rule.waitForIdle()
        tag("quickCheck").assertIsEnabled()
        tag("scanAll").assertIsEnabled()
    }

    @Test
    fun shortestWithNoSegmentsHighlightsTheQuickCheckOnlyAtTheLastStep() {
        val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        val host = SessionHost(TickingClock(), Dispatchers.Unconfined)
        runBlocking { host.dispatch { SessionEvent.SolvePlaybackStarted(scrambled, solution, it, bundle.tutorConfig) } }
        // Labels for other Moves set no boundary.
        val other = SegmentLabels(listOf(r), listOf(1), listOf(null))
        rule.setContent {
            val current by host.state.collectAsState()
            CubentiaTheme {
                PreferenceProvider(netPreferences()) {
                    state =
                        rememberSolutionPlaybackState(current, reduceMotion = true, onEvent = { event ->
                            runBlocking { host.dispatch { event } }
                        })
                    SolutionPlayback(
                        state,
                        strings,
                        Modifier.fillMaxSize(),
                        quickCheck =
                            dev.cubentia.app.scan
                                .QuickCheckCapture {},
                        segments = other,
                    )
                }
            }
        }
        rule.waitForIdle()
        click("followOnMyCube")
        rule.waitUntil(5_000) { host.state.value.isPhysical }
        rule.waitForIdle()
        repeat(solution.size) {
            assertQuickCheckHighlighted(false)
            click("done")
        }
        assertTrue(state.atEnd)
        assertQuickCheckHighlighted(true)
    }

    @Test
    fun segmentLabelNamesTheCurrentSegmentAboveTheCounterOnlyForItsOwnMoves() {
        val host = SessionHost(TickingClock(), Dispatchers.Unconfined)
        runBlocking { host.dispatch { SessionEvent.SolvePlaybackStarted(scrambled, solution, it) } }
        val labels =
            SegmentLabels(
                solution,
                listOf(2, 3),
                listOf(
                    dev.cubentia.domain.text
                        .Text("stage.stage-02-first-cross.title"),
                    dev.cubentia.domain.text
                        .Text("case.case-oll-01.name"),
                ),
            )
        var shown by mutableStateOf<SegmentLabels?>(labels)
        rule.setContent {
            val current by host.state.collectAsState()
            CubentiaTheme {
                PreferenceProvider(netPreferences()) {
                    state =
                        rememberSolutionPlaybackState(current, reduceMotion = true, onEvent = { event ->
                            runBlocking { host.dispatch { event } }
                        })
                    SolutionPlayback(state, strings, Modifier.fillMaxSize(), segments = shown)
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("playback:segment").assertTextEquals("First cross")
        val segment = rule.onNodeWithTag("playback:segment").fetchSemanticsNode().boundsInRoot
        val counter = rule.onNodeWithTag("playback:counter").fetchSemanticsNode().boundsInRoot
        assertTrue(segment.bottom <= counter.top)
        rule.runOnIdle { state.seekTo(1.0) }
        rule.waitForIdle()
        rule.onNodeWithTag("playback:segment").assertTextEquals("OLL 1")

        // Physical: the step to do next names its segment; none once every step is done.
        rule.runOnIdle { state.seekTo(0.0) }
        rule.runOnIdle { state.followOnMyCube() }
        rule.waitUntil(5_000) { host.state.value.isPhysical }
        rule.waitForIdle()
        rule.onNodeWithTag("playback:segment").assertTextEquals("First cross")
        repeat(3) {
            rule.onNodeWithTag("playback:done").performClick()
            rule.waitForIdle()
        }
        rule.onNodeWithTag("playback:segment").assertDoesNotExist()

        // Labels for other Moves are never shown.
        rule.runOnIdle { shown = labels.copy(moves = listOf(r)) }
        rule.waitForIdle()
        rule.onNodeWithTag("playback:segment").assertDoesNotExist()
        rule.runOnIdle { state.stepBack() }
        rule.waitForIdle()
        rule.onNodeWithTag("playback:segment").assertDoesNotExist()
    }
}
