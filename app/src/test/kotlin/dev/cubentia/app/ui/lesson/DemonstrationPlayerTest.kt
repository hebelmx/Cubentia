package dev.cubentia.app.ui.lesson

import android.app.Application
import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.render.NetEmphasis
import dev.cubentia.app.render.RenderedArrow
import dev.cubentia.app.render.RenderedArrowKey
import dev.cubentia.app.render.RenderedStickersKey
import dev.cubentia.app.render.StickerDimmedKey
import dev.cubentia.app.render.StickerHighlightedKey
import dev.cubentia.app.session.whiteCrossLesson
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.content.FaceletString
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.FaceTurn
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.cube.NotationResult
import dev.cubentia.domain.cube.Turn
import dev.cubentia.domain.input.ViewOrbit
import dev.cubentia.domain.playback.Demonstration
import dev.cubentia.domain.playback.DemonstrationResult
import dev.cubentia.domain.playback.PlaybackSpeed
import dev.cubentia.domain.predicate.Piece
import dev.cubentia.domain.predicate.WhiteCrossSolved
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** AC 2–3: the white-cross Demonstration on the net, its transport, and reduce motion. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp")
class DemonstrationPlayerTest {
    @get:Rule
    val rule = createComposeRule()

    private val strings =
        ContentStrings((ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle.strings)

    // Preserving the cross, as a later Lesson would (AD-6), so the Keep emphasis has pieces to light.
    private val demonstration =
        (Demonstration.of(whiteCrossLesson().copy(preserve = WhiteCrossSolved)) as DemonstrationResult.Ready).demonstration
    private val entry = CubeState.SOLVED.apply(FaceTurn(Face.F, Turn.CLOCKWISE))
    private val whiteGreen = Piece(setOf(Color.WHITE, Color.GREEN))
    private val centers = Face.entries.map { it.ordinal * 9 + 4 }

    private lateinit var state: DemonstrationPlayerState
    private lateinit var accessibilityHost: android.view.View

    private val resolver get() = RuntimeEnvironment.getApplication().contentResolver

    @After
    fun resetAnimatorScale() {
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    private fun show(
        reduceMotion: Boolean = false,
        demo: Demonstration = demonstration,
    ) {
        rule.setContent {
            accessibilityHost = androidx.compose.ui.platform.LocalView.current
            CubentiaTheme {
                state = rememberDemonstrationPlayerState(demo, reduceMotion)
                DemonstrationPlayer(state, strings, Modifier.fillMaxSize())
            }
        }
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

    private fun moves(text: String) = (Notation.parse(text) as NotationResult.Parsed).moves

    /** The white-cross Lesson from SOLVED + [entry], with one step per entry of [steps]. */
    private fun demo(
        entry: String,
        vararg steps: String,
    ): Demonstration {
        val base = whiteCrossLesson()
        val lesson =
            base.copy(
                entryState = FaceletString.encode(CubeState.SOLVED.apply(moves(entry)).toFacelets()),
                steps = steps.map { base.steps.single().copy(moves = it) },
            )
        return (Demonstration.of(lesson) as DemonstrationResult.Ready).demonstration
    }

    /** The shared transport's counter keeps its pre-#201 look here: `data` in `ink-secondary`. */
    private fun assertDefaultCounterStyle() {
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        rule.onNodeWithTag("playback:counter").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(
            dev.cubentia.app.ui.theme.CubentiaExtraTextStyles.data
                .copy(color = dev.cubentia.app.ui.theme.LightTokens.inkSecondary),
            layouts.single().layoutInput.style,
        )
    }

    private fun assertCounter(text: String) = rule.onNodeWithTag("playback:counter").assertTextEquals(text)

    /** The stickers whose highlight semantics are set, read against the drawn facelets' [pieces]. */
    private fun assertHighlighted(pieces: Set<Piece>) {
        val drawn = state.renderer.renderedFacelets()
        for (index in 0 until Facelets.SIZE) {
            val piece = Piece.at(drawn, index)
            assertEquals("highlighted $index", piece != null && piece in pieces, flag(StickerHighlightedKey, index))
        }
    }

    private fun flag(
        key: SemanticsPropertyKey<Boolean>,
        index: Int,
    ): Boolean {
        val draw = rule.onNodeWithTag("cube3d").fetchSemanticsNode().config[RenderedStickersKey][index]
        return when (key) {
            StickerDimmedKey -> draw.dimmed
            StickerHighlightedKey -> draw.highlighted
            else -> error("Unknown sticker flag")
        }
    }

    /** Every sticker is dimmed exactly when its piece is outside the step, and outlined exactly when it is the white-green edge. */
    private fun assertEmphasis(drawn: Facelets) {
        val lit =
            demonstration.steps
                .single()
                .focus.lit
        for (index in 0 until Facelets.SIZE) {
            val piece = Piece.at(drawn, index)
            assertEquals("dimmed $index", piece != null && piece !in lit, flag(StickerDimmedKey, index))
            assertEquals("highlighted $index", piece == whiteGreen, flag(StickerHighlightedKey, index))
        }
        centers.forEach { assertEquals(false, flag(StickerDimmedKey, it)) }
    }

    @Test
    fun `the step dims off-step pieces, keeps the cross lit and outlines the white-green edge`() {
        show()
        rule.waitForIdle()
        assertEquals(entry.toFacelets(), state.renderer.renderedFacelets())
        assertEmphasis(entry.toFacelets())
        assertEquals(RenderedArrow("F'", 1f), rule.onNodeWithTag("cube3d").fetchSemanticsNode().config[RenderedArrowKey])
        // Off the F layer and not a cross edge: the DB edge (34, 52) and the DBL corner (33, 42, 53).
        listOf(34, 52, 33, 42, 53).forEach { assertEquals(true, flag(StickerDimmedKey, it)) }
        // Keep: the white-red edge (5, 10) stays lit, without the outline.
        listOf(5, 10).forEach {
            assertEquals(false, flag(StickerDimmedKey, it))
            assertEquals(false, flag(StickerHighlightedKey, it))
        }
        rule.onNodeWithTag("playback:counter").assertTextEquals("0 / 1")
        assertDefaultCounterStyle()
        rule.onNodeWithTag("playback:move").assertTextEquals("F'")
        rule.onNodeWithTag("playback:back").assertIsNotEnabled()

        rule.onNodeWithTag("playback:playPause").performClick()
        rule.waitForIdle()
        assertEquals(CubeState.SOLVED.toFacelets(), state.renderer.renderedFacelets())
        rule.onNodeWithTag("playback:counter").assertTextEquals("1 / 1")
        rule.onNodeWithTag("playback:move").assertTextEquals("F'")
        // The outline followed the white-green edge home to UF (7, 19).
        assertEmphasis(CubeState.SOLVED.toFacelets())
        listOf(7, 19).forEach { assertEquals(true, flag(StickerHighlightedKey, it)) }
        rule.onNodeWithTag("playback:forward").assertIsNotEnabled()
        rule.onNodeWithTag("playback:end").assertIsNotEnabled()
        assertFalse(state.isPlaying)
    }

    @Test
    fun `the MoveNote of the shown Move sits under it, and only the announcer is a live region for it`() {
        show()
        rule.onNodeWithTag("playback:forward").performClick()
        rule.waitForIdle()
        val move = checkNotNull(state.currentMove)
        val note = rule.onNodeWithTag("playback:note")
        note.assertTextEquals(
            strings.resolve(
                dev.cubentia.domain.playback.MoveNote
                    .of(move),
            ),
        )
        assertEquals(null, note.fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion))
    }

    private fun noteOf(move: String) =
        strings.resolve(
            dev.cubentia.domain.playback.MoveNote
                .of(moves(move).single()),
        )

    private fun announcer() = rule.onNodeWithTag("demonstration:announce").fetchSemanticsNode().config

    /** What the announcer holds, in its polite live region; null when it is quiet, with neither. */
    private fun announced(): String? {
        val config = announcer()
        val text = config.getOrNull(SemanticsProperties.ContentDescription)?.single()
        assertEquals(text?.let { LiveRegionMode.Polite }, config.getOrNull(SemanticsProperties.LiveRegion))
        return text
    }

    /** Clicks [tag] with the clock stopped and runs the composition, still short of the announcer's gap. */
    private fun clickWithoutWaiting(tag: String) {
        rule.onNodeWithTag(tag).performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
    }

    /** [clickWithoutWaiting] for the scrubber, whose semantics action takes no frame time of its own. */
    private fun scrubWithoutWaiting(boundary: Float) {
        rule.onNodeWithTag("playback:scrub").performSemanticsAction(SemanticsActions.SetProgress) { it(boundary) }
        // The slider's change takes a few frames to reach the announcer; this is still short of its gap.
        repeat(6) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
    }

    private fun assertAnnouncedAfterGap(text: String) {
        assertEquals(null, announced())
        rule.mainClock.advanceTimeBy(400)
        assertEquals(text, announced())
    }

    @Test
    fun `the announcer is silent on entry and speaks the unchanged note on the first Step forward`() {
        show()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(500)
        assertEquals(null, announced())
        rule.onNodeWithTag("playback:note").assertTextEquals(noteOf("F'"))
        clickWithoutWaiting("playback:forward")
        rule.onNodeWithTag("playback:note").assertTextEquals(noteOf("F'"))
        // Empty for longer than Compose's 100 ms accessibility event interval.
        rule.mainClock.advanceTimeBy(80)
        assertEquals(null, announced())
        rule.mainClock.advanceTimeBy(320)
        assertEquals(noteOf("F'"), announced())
        // Exactly one live region carries the note.
        val liveRegions = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)
        rule
            .onAllNodes(liveRegions and (hasText(noteOf("F'")) or hasContentDescription(noteOf("F'"))), useUnmergedTree = true)
            .assertCountEquals(1)
    }

    @Test
    fun `the announcer goes quiet after about a second and a half`() {
        show()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        clickWithoutWaiting("playback:forward")
        assertAnnouncedAfterGap(noteOf("F'"))
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(noteOf("F'"), announced())
        rule.mainClock.advanceTimeBy(500)
        assertEquals(null, announced())
    }

    @Test
    fun `later Moves, Step Back and a scrub announce the note of the shown Move`() {
        val three = demo("F U R", "R'", "U'", "F'")
        show(demo = three)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        clickWithoutWaiting("playback:forward")
        assertAnnouncedAfterGap(noteOf("R'"))
        clickWithoutWaiting("playback:forward")
        assertAnnouncedAfterGap(noteOf("U'"))
        clickWithoutWaiting("playback:back")
        rule.mainClock.advanceTimeBy(600)
        assertEquals(noteOf("R'"), announced())
        scrubWithoutWaiting(3f)
        assertAnnouncedAfterGap(noteOf("F'"))
        // Back to the entry position: no longer entry, so it is spoken.
        scrubWithoutWaiting(0f)
        assertAnnouncedAfterGap(noteOf("R'"))
    }

    /** Samples the announcer every frame for a second: it holds [text] or nothing, and does hold [text]. */
    private fun assertOnlyAnnounces(text: String) {
        val heard =
            List(60) {
                rule.mainClock.advanceTimeByFrame()
                announced()
            }
        assertEquals(setOf(text), heard.filterNotNull().toSet())
    }

    @Test
    fun `an animated Step Back and rapid animated steps announce only the settled note`() {
        val three = demo("F U R", "R'", "U'", "F'")
        show(demo = three)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        repeat(3) { rule.onNodeWithTag("playback:forward").performClick() }
        assertOnlyAnnounces(noteOf("F'"))
        clickWithoutWaiting("playback:back")
        assertOnlyAnnounces(noteOf("U'"))
        repeat(2) { rule.onNodeWithTag("playback:forward").performClick() }
        assertOnlyAnnounces(noteOf("F'"))
        repeat(2) { rule.onNodeWithTag("playback:back").performClick() }
        assertOnlyAnnounces(noteOf("R'"))
    }

    @Test
    fun `scrubbing back to the entry position announces the entry note`() {
        val three = demo("F U R", "R'", "U'", "F'")
        show(demo = three)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        scrubWithoutWaiting(3f)
        assertAnnouncedAfterGap(noteOf("F'"))
        scrubWithoutWaiting(0f)
        assertEquals(0, state.position)
        assertAnnouncedAfterGap(noteOf("R'"))
    }

    @Test
    fun `a replaced player state starts silent`() {
        var reduceMotion by mutableStateOf(false)
        rule.setContent {
            CubentiaTheme {
                state = rememberDemonstrationPlayerState(demonstration, reduceMotion)
                DemonstrationPlayer(state, strings, Modifier.fillMaxSize())
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        clickWithoutWaiting("playback:forward")
        assertAnnouncedAfterGap(noteOf("F'"))
        val replaced = state
        reduceMotion = true
        repeat(30) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
        assertNotEquals(replaced, state)
        assertEquals(null, announced())
    }

    @Test
    fun `playing announces each Move's note`() {
        val three = demo("F U R", "R'", "U'", "F'")
        show(demo = three)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        clickWithoutWaiting("playback:playPause")
        rule.mainClock.advanceTimeBy(300)
        assertEquals(noteOf("R'"), announced())
        rule.mainClock.advanceTimeBy(600)
        assertEquals(noteOf("U'"), announced())
        rule.mainClock.advanceTimeBy(600)
        assertEquals(noteOf("F'"), announced())
    }

    @Test
    fun `a newer Move replaces a pending announcement`() {
        val three = demo("F U R", "R'", "U'", "F'")
        show(reduceMotion = true, demo = three)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        clickWithoutWaiting("playback:forward")
        clickWithoutWaiting("playback:forward")
        assertAnnouncedAfterGap(noteOf("U'"))
    }

    @Test
    fun `the same note twice in a row empties the announcer and fills it again`() {
        show(reduceMotion = true, demo = demo("F F", "F F"))
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        clickWithoutWaiting("playback:forward")
        assertAnnouncedAfterGap(noteOf("F"))
        clickWithoutWaiting("playback:forward")
        assertAnnouncedAfterGap(noteOf("F"))
    }

    @Test
    fun `Restart after the first Move replays it and announces it again`() {
        show()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        clickWithoutWaiting("playback:forward")
        assertAnnouncedAfterGap(noteOf("F'"))
        rule.mainClock.advanceTimeBy(2_000)
        assertEquals(null, announced())
        // Restart ends on position 1 again, with the same note.
        clickWithoutWaiting("playback:restart")
        assertAnnouncedAfterGap(noteOf("F'"))
        assertEquals(1, state.position)
    }

    @Test
    fun `a Demonstration without Moves stays silent`() {
        show(demo = demo("F", "", ""))
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(500)
        assertEquals(null, announced())
    }

    @Test
    @Config(qualifiers = "w384dp-h280dp")
    fun `with the visible note scrolled out of view the platform tree still holds its announcement`() {
        show(reduceMotion = true)
        rule.waitForIdle()
        val app =
            androidx.test.core.app.ApplicationProvider
                .getApplicationContext<Application>()
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.view.accessibility.AccessibilityManager::class.java)).apply {
            setEnabled(true)
            setTouchExplorationEnabled(true)
            setEnabledAccessibilityServiceList(listOf(android.accessibilityservice.AccessibilityServiceInfo()))
        }
        // Wholly clipped by the transport pane.
        assertEquals(
            0f,
            rule
                .onNodeWithTag("playback:note")
                .fetchSemanticsNode()
                .boundsInRoot.height,
        )
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("playback:forward").performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        assertAnnouncedAfterGap(noteOf("F'"))
        assertEquals(
            0f,
            rule
                .onNodeWithTag("playback:note")
                .fetchSemanticsNode()
                .boundsInRoot.height,
        )
        val id = rule.onNodeWithTag("demonstration:announce").fetchSemanticsNode().id
        rule.runOnUiThread {
            val info = checkNotNull(checkNotNull(accessibilityHost.accessibilityNodeProvider).createAccessibilityNodeInfo(id))
            assertEquals(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE, info.liveRegion)
            assertEquals(noteOf("F'"), info.contentDescription.toString())
            assertTrue(info.isVisibleToUser)
        }
    }

    @Test
    fun `the shared transport never makes its note a live region, its owner announces it`() {
        rule.setContent {
            CubentiaTheme {
                state = rememberDemonstrationPlayerState(demonstration, reduceMotion = true)
                dev.cubentia.app.ui.playback
                    .PlaybackTransport(state, strings, note = noteOf("F'"))
            }
        }
        assertEquals(
            null,
            rule
                .onNodeWithTag("playback:note")
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.LiveRegion),
        )
    }

    @Test
    fun `step back, step forward, end and restart move the counter`() {
        show()
        rule.onNodeWithTag("playback:forward").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("playback:counter").assertTextEquals("1 / 1")
        rule.onNodeWithTag("playback:back").assertIsEnabled().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("playback:counter").assertTextEquals("0 / 1")
        assertEquals(entry.toFacelets(), state.renderer.renderedFacelets())
        rule.onNodeWithTag("playback:end").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("playback:counter").assertTextEquals("1 / 1")
        assertEquals(CubeState.SOLVED.toFacelets(), state.renderer.renderedFacelets())
        rule.onNodeWithTag("playback:restart").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("playback:counter").assertTextEquals("1 / 1")
        assertEquals(CubeState.SOLVED.toFacelets(), state.renderer.renderedFacelets())
    }

    private fun arrow() =
        rule
            .onNodeWithTag("cube3d")
            .fetchSemanticsNode()
            .config[RenderedArrowKey]
            .notation

    @Test
    fun `step back points the arrow at the inverse Move being turned`() {
        show()
        rule.onNodeWithTag("playback:forward").performClick()
        rule.waitForIdle()
        assertEquals("F'", arrow())
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("playback:back").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        // Mid-flip the cube turns F, and so does the arrow.
        assertNotEquals(entry.toFacelets(), state.renderer.renderedFacelets())
        assertEquals("F", arrow())
        rule.mainClock.advanceTimeBy(300)
        assertEquals(entry.toFacelets(), state.renderer.renderedFacelets())
        assertEquals("F'", arrow())
    }

    @Test
    fun `rapid steps keep the arrow and the targets on the Move the renderer is turning`() {
        val three = demo("F U R", "R'", "U'", "F'")
        val emphases = three.steps.map { NetEmphasis(lit = it.focus.lit, highlighted = it.focus.target) }
        // Each step lights a different layer, so a mismatched step shows.
        assertEquals(3, emphases.toSet().size)

        fun assertShowing(
            move: String,
            step: Int,
        ) {
            assertEquals(move, arrow())
            assertEquals(emphases[step], state.emphasis)
            assertHighlighted(three.steps[step].focus.target)
        }
        show(demo = three)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        repeat(3) { rule.onNodeWithTag("playback:forward").performClick() }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        assertCounter("3 / 3")
        assertShowing("R'", 0)
        rule.mainClock.advanceTimeBy(210)
        assertShowing("U'", 1)
        rule.mainClock.advanceTimeBy(210)
        assertShowing("F'", 2)
        rule.mainClock.advanceTimeBy(300)
        assertEquals(CubeState.SOLVED.toFacelets(), state.renderer.renderedFacelets())
        assertShowing("F'", 2)

        // Step Back twice: the undone Moves' steps, in the order their inverses turn.
        repeat(2) { rule.onNodeWithTag("playback:back").performClick() }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        assertCounter("1 / 3")
        assertShowing("F", 2)
        rule.mainClock.advanceTimeBy(210)
        assertShowing("U", 1)
        rule.mainClock.advanceTimeBy(300)
        assertEquals(CubeState.SOLVED.apply(moves("F U")).toFacelets(), state.renderer.renderedFacelets())
        assertShowing("R'", 0)
    }

    @Test
    fun `rapid steps keep the transport's Move label on the Move the renderer is turning`() {
        val three = demo("F U R", "R'", "U'", "F'")

        fun assertLabel(move: String) {
            rule.onNodeWithTag("playback:move").assertTextEquals(move)
            assertEquals(move, arrow())
        }
        show(demo = three)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        repeat(3) { rule.onNodeWithTag("playback:forward").performClick() }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        assertCounter("3 / 3")
        assertLabel("R'")
        rule.mainClock.advanceTimeBy(210)
        assertLabel("U'")
        rule.mainClock.advanceTimeBy(210)
        assertLabel("F'")
        rule.mainClock.advanceTimeBy(300)
        assertLabel("F'")

        repeat(2) { rule.onNodeWithTag("playback:back").performClick() }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        assertCounter("1 / 3")
        assertLabel("F")
        rule.mainClock.advanceTimeBy(210)
        assertLabel("U")
        rule.mainClock.advanceTimeBy(300)
        // Idle: back to the controller's current Move.
        assertLabel("R'")
    }

    @Test
    fun `view controls turn and reset the camera without moving the playback`() {
        show(reduceMotion = true)
        rule.onNodeWithTag("stage:viewRotated").assertDoesNotExist()
        rule.onNodeWithTag("playback:forward").performClick()
        rule.waitForIdle()
        assertCounter("1 / 1")
        val drawn = state.renderer.renderedFacelets()
        rule.onNodeWithTag("stage:viewMenu").performClick()
        rule.onNodeWithTag("viewRotate:right").performClick()
        rule.waitForIdle()
        assertEquals(ViewOrbit.DEFAULT.rotated(-ViewOrbit.STEP_DEGREES, 0.0), state.renderer.orbit)
        assertCounter("1 / 1")
        assertEquals(1, state.position)
        assertFalse(state.isPlaying)
        assertEquals(drawn, state.renderer.renderedFacelets())
        val badge = rule.onNodeWithTag("stage:viewRotated")
        val cubeBounds = rule.onNodeWithTag("cube3d").fetchSemanticsNode().boundsInRoot
        // In a Lesson Show me Demonstration (no frame label), the badge sits first above the cube.
        assertTrue(badge.fetchSemanticsNode().boundsInRoot.bottom <= cubeBounds.top)
        assertDirectTraversal("stage:viewRotated", "cube3d")
        badge.performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("stage:viewRotated").assertDoesNotExist()
        assertEquals(ViewOrbit.DEFAULT, state.renderer.orbit)
        assertCounter("1 / 1")
        assertEquals(drawn, state.renderer.renderedFacelets())
    }

    @Test
    fun `speed buttons select the speed`() {
        show()
        rule.onNodeWithTag("playback:speed:NORMAL").assertIsSelected()
        rule.onNodeWithTag("playback:speed:DOUBLE").performClick()
        rule.onNodeWithTag("playback:speed:DOUBLE").assertIsSelected()
        rule.onNodeWithTag("playback:speed:NORMAL").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
        assertEquals(PlaybackSpeed.DOUBLE, state.speed)
    }

    @Test
    fun `with reduce motion the net snaps to the target within one frame`() {
        show(reduceMotion = true)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("playback:playPause").performClick()
        rule.mainClock.advanceTimeByFrame()
        assertEquals(CubeState.SOLVED.toFacelets(), state.renderer.renderedFacelets())
    }

    @Test
    fun `without reduce motion the Move animates over the flip`() {
        show(reduceMotion = false)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("playback:playPause").performClick()
        rule.mainClock.advanceTimeByFrame()
        assertNotEquals(CubeState.SOLVED.toFacelets(), state.renderer.renderedFacelets())
        rule.mainClock.advanceTimeBy(300)
        assertEquals(CubeState.SOLVED.toFacelets(), state.renderer.renderedFacelets())
    }

    @Test
    fun `reduce motion is on at animator scale 0`() {
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        var reduce = false
        rule.setContent { reduce = rememberReduceMotion() }
        rule.waitForIdle()
        assertTrue(reduce)
    }

    @Test
    fun `reduce motion is off at animator scale 1`() {
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        var reduce = true
        rule.setContent { reduce = rememberReduceMotion() }
        rule.waitForIdle()
        assertFalse(reduce)
    }

    @Test
    fun `the Reduce motion preference makes the default player snap with system animations on`() {
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        val store =
            dev.cubentia.app.preferences
                .PreferenceStore()
        store.update(
            dev.cubentia.application.preference.Preference
                .ReduceMotion(true),
        )
        rule.setContent {
            CubentiaTheme {
                dev.cubentia.app.preferences.PreferenceProvider(store) {
                    state = rememberDemonstrationPlayerState(demonstration)
                    DemonstrationPlayer(state, strings, Modifier.fillMaxSize())
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("playback:playPause").performClick()
        rule.mainClock.advanceTimeByFrame()
        assertEquals(CubeState.SOLVED.toFacelets(), state.renderer.renderedFacelets())
    }

    @Test
    fun `the player reads reduce motion from the system by default`() {
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        rule.setContent {
            CubentiaTheme {
                state = rememberDemonstrationPlayerState(demonstration)
                DemonstrationPlayer(state, strings, Modifier.fillMaxSize())
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("playback:playPause").performClick()
        rule.mainClock.advanceTimeByFrame()
        assertEquals(CubeState.SOLVED.toFacelets(), state.renderer.renderedFacelets())
    }

    @Test
    fun `the frame loop plays one Move per step at the chosen speed`() {
        val three = demo("F U R", "R'", "U'", "F'")
        show(demo = three)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("playback:playPause").performClick()
        rule.mainClock.advanceTimeByFrame()
        assertCounter("1 / 3")
        rule.mainClock.advanceTimeBy(650)
        assertCounter("2 / 3")
        rule.onNodeWithTag("playback:speed:DOUBLE").performClick()
        rule.mainClock.advanceTimeBy(350)
        assertCounter("3 / 3")
        assertFalse(state.isPlaying)
    }

    @Test
    fun `at double speed the next Move comes after 300 ms`() {
        val three = demo("F U R", "R'", "U'", "F'")
        show(demo = three)
        rule.waitForIdle()
        rule.onNodeWithTag("playback:speed:DOUBLE").performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("playback:playPause").performClick()
        rule.mainClock.advanceTimeByFrame()
        assertCounter("1 / 3")
        rule.mainClock.advanceTimeBy(350)
        assertCounter("2 / 3")
    }

    @Test
    fun `restart from the end snaps back to the start and plays on`() {
        val three = demo("F U R", "R'", "U'", "F'")
        show(demo = three)
        rule.onNodeWithTag("playback:end").performClick()
        rule.waitForIdle()
        assertCounter("3 / 3")
        assertEquals(CubeState.SOLVED.toFacelets(), state.renderer.renderedFacelets())
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("playback:restart").performClick()
        rule.mainClock.advanceTimeByFrame()
        // Snap(0) then Animate(first Move): the counter shows 1 / 3 and the net is back at the start mid-flip.
        assertCounter("1 / 3")
        assertTrue(state.isPlaying)
        assertEquals(three.start.toFacelets(), state.renderer.renderedFacelets())
    }

    @Test
    fun `each step of a two-step lesson outlines its own target`() {
        val two = demo("F U", "U'", "F'")
        show(reduceMotion = true, demo = two)
        rule.onNodeWithTag("playback:forward").performClick()
        rule.waitForIdle()
        assertCounter("1 / 2")
        assertHighlighted(two.steps[0].focus.target)
        assertEquals(
            3,
            two.steps[0]
                .focus.target.size,
        )
        rule.onNodeWithTag("playback:forward").performClick()
        rule.waitForIdle()
        assertCounter("2 / 2")
        assertHighlighted(setOf(whiteGreen))
    }

    @Test
    fun `steps without Moves draw no emphasis`() {
        show(demo = demo("F", "", ""))
        rule.waitForIdle()
        assertCounter("0 / 0")
        assertEquals(false, flag(StickerDimmedKey, 0))
    }

    @Test
    fun `speed buttons are announced as a single-choice group`() {
        show()
        rule
            .onNodeWithTag("playback:speed:HALF")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
    }

    @Test
    fun `an empty Demonstration disables the transport`() {
        val empty = (Demonstration.of(whiteCrossLesson().copy(steps = emptyList())) as DemonstrationResult.Ready).demonstration
        rule.setContent {
            CubentiaTheme {
                state = rememberDemonstrationPlayerState(empty, reduceMotion = false)
                DemonstrationPlayer(state, strings, Modifier.fillMaxSize())
            }
        }
        listOf("restart", "back", "playPause", "forward", "end").forEach { rule.onNodeWithTag("playback:$it").assertIsNotEnabled() }
        rule.onNodeWithTag("playback:counter").assertTextEquals("0 / 0")
        rule.onNodeWithTag("playback:move").assertTextEquals("")
        // No step, no emphasis: stickers carry no dim or highlight semantics.
        assertEquals(false, flag(StickerDimmedKey, 0))
    }

    @Test
    fun `a stalled frame lets at most one Move's step pass`() {
        assertEquals(PlaybackSpeed.NORMAL.stepMillis, frameDelta(now = 6_000, last = 1_000, speed = PlaybackSpeed.NORMAL))
        assertEquals(PlaybackSpeed.DOUBLE.stepMillis, frameDelta(now = 6_000, last = 1_000, speed = PlaybackSpeed.DOUBLE))
        assertEquals(16L, frameDelta(now = 1_016, last = 1_000, speed = PlaybackSpeed.NORMAL))
    }

    @Test
    fun `a chip tap or a scrub pauses and snaps the Demonstration to that Move boundary`() {
        val three = demo("F U R", "R'", "U'", "F'")
        show(demo = three)
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("playback:playPause").performClick()
        rule.mainClock.advanceTimeByFrame()
        assertTrue(state.isPlaying)
        rule.onNodeWithTag("playback:chip:1").performClick()
        rule.mainClock.advanceTimeByFrame()
        assertFalse(state.isPlaying)
        assertEquals(2, state.position)
        assertEquals(three.start.apply(three.moves.take(2)).toFacelets(), state.renderer.renderedFacelets())
        rule.onNodeWithTag("playback:chip:1").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Current move"))

        rule.onNodeWithTag("playback:scrub").performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        rule.mainClock.advanceTimeByFrame()
        assertFalse(state.isPlaying)
        assertEquals(1, state.position)
        assertEquals(three.start.apply(three.moves.take(1)).toFacelets(), state.renderer.renderedFacelets())
        rule.onNodeWithTag("playback:chip:0").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Current move"))
    }
}
