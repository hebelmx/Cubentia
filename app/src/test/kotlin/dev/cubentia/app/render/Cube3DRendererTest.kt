package dev.cubentia.app.render

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Application
import android.graphics.Rect
import android.os.Looper
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.cubentia.app.R
import dev.cubentia.app.preferences.LocalRenderStyle
import dev.cubentia.app.preferences.PreferenceProvider
import dev.cubentia.app.preferences.PreferenceStore
import dev.cubentia.app.session.allMoves
import dev.cubentia.app.ui.editor.colorName
import dev.cubentia.app.ui.theme.CubeTokens
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.application.preference.AnimationSpeed
import dev.cubentia.application.preference.Preference
import dev.cubentia.domain.cube.Axis
import dev.cubentia.domain.cube.CubeRotation
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.FaceTurn
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.cube.NotationResult
import dev.cubentia.domain.cube.Slice
import dev.cubentia.domain.cube.SliceTurn
import dev.cubentia.domain.cube.Turn
import dev.cubentia.domain.input.DragPreview
import dev.cubentia.domain.input.MoveArrow
import dev.cubentia.domain.input.ScreenPoint
import dev.cubentia.domain.input.Vector3
import dev.cubentia.domain.input.ViewOrbit
import dev.cubentia.domain.input.ViewPose
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class Cube3DRendererTest {
    @get:Rule val rule = createComposeRule()

    @Test fun netAndMeshHaveIdenticalAppearanceWithGlyphsOnAndOff() {
        val state = CubeState.SOLVED.apply(allMoves.take(19)).toFacelets()
        val net = Net2DRenderer(state)
        val cube = Cube3DRenderer(state)
        var glyphs by mutableStateOf(false)
        rule.setContent {
            Column {
                net.Content(RenderStyle(glyphs), Modifier.size(300.dp, 225.dp))
                cube.Content(RenderStyle(glyphs), Modifier.size(300.dp))
            }
        }
        listOf(false, true, false).forEach { enabled ->
            rule.runOnIdle { glyphs = enabled }
            rule.waitForIdle()
            val draws = rule.onNodeWithTag("cube3d").fetchSemanticsNode().config[RenderedStickersKey]
            draws.forEachIndexed { i, draw ->
                val cell = rule.onNodeWithTag("sticker:$i").fetchSemanticsNode().config
                assertEquals(cell[StickerColorKey], Color(draw.fill))
                assertEquals(cell.getOrNull(StickerGlyphInkKey), draw.glyphInk?.let { Color(it) })
                assertEquals(enabled, draw.glyph != null)
            }
        }
    }

    @Test
    fun glyphToggleDoesNotCompleteAnActiveTurnEarly() {
        val cube = Cube3DRenderer()
        var glyphs by mutableStateOf(false)
        rule.setContent { cube.Content(RenderStyle(glyphs), Modifier.size(300.dp)) }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val move = allMoves.first()
        val target = CubeState.SOLVED.apply(move).toFacelets()
        rule.runOnIdle { cube.submit(listOf(PresentationItem.Animate(move, 1, target))) }
        rule.mainClock.advanceTimeBy(50)
        rule.runOnIdle { glyphs = true }
        rule.mainClock.advanceTimeBy(50)
        assertEquals(CubeState.SOLVED.toFacelets(), cube.renderedFacelets())
        rule.mainClock.advanceTimeBy(150)
        assertEquals(target, cube.renderedFacelets())
        val draws = rule.onNodeWithTag("cube3d").fetchSemanticsNode().config[RenderedStickersKey]
        assertTrue(draws.all { it.glyph != null && it.glyphInk != null })
    }

    @Test
    fun animationSpeedPreferenceScalesTheTurnThroughTheProvidedStyle() {
        val cube = Cube3DRenderer()
        val store = PreferenceStore()
        store.update(Preference.Speed(AnimationSpeed.FAST))
        rule.setContent { PreferenceProvider(store) { cube.Content(LocalRenderStyle.current, Modifier.size(300.dp)) } }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val first = CubeState.SOLVED.apply(allMoves.first())
        rule.runOnIdle { cube.submit(listOf(PresentationItem.Animate(allMoves.first(), 1, first.toFacelets()))) }
        // FAST: 100 ms instead of 200 ms.
        rule.mainClock.advanceTimeBy(150)
        assertEquals(first.toFacelets(), cube.renderedFacelets())

        rule.runOnIdle { store.update(Preference.Speed(AnimationSpeed.SLOW)) }
        rule.mainClock.advanceTimeByFrame()
        val second = first.apply(allMoves.first())
        rule.runOnIdle { cube.submit(listOf(PresentationItem.Animate(allMoves.first(), 2, second.toFacelets()))) }
        // SLOW: 400 ms instead of 200 ms.
        rule.mainClock.advanceTimeBy(300)
        assertEquals(first.toFacelets(), cube.renderedFacelets())
        rule.mainClock.advanceTimeBy(200)
        assertEquals(second.toFacelets(), cube.renderedFacelets())
    }

    @Test
    fun contentHandsTheRendererFovToTheGlRenderer() {
        val cube = Cube3DRenderer()
        rule.setContent { cube.Content(RenderStyle(), Modifier.size(300.dp), onMoveIntent = {}) }
        rule.waitForIdle()
        assertEquals(38.0, checkNotNull(cube.glFovDegrees), 0.0)
        rule.runOnIdle { cube.fovDegrees = 34.0 }
        rule.waitForIdle()
        assertEquals(34.0, checkNotNull(cube.glFovDegrees), 0.0)
        rule.runOnIdle { cube.fovDegrees = 38.0 }
        rule.waitForIdle()
        assertEquals(38.0, checkNotNull(cube.glFovDegrees), 0.0)
    }

    @Test
    fun heldGhostTimesOutWithoutChangingTheMeshOrCommittedCube() {
        val cube = Cube3DRenderer()
        rule.setContent { cube.Content(RenderStyle(), Modifier.size(300.dp), onMoveIntent = {}) }
        rule.waitForIdle()
        val baseline = checkNotNull(cube.glSnapshot)
        val move = FaceTurn(Face.R, Turn.CLOCKWISE)
        rule.runOnIdle {
            cube.beginDrag()
            cube.showPreview(DragPreview.Active(move, 54.0), Offset(50f, 50f))
        }
        val ghost = checkNotNull(cube.glSnapshot)
        assertEquals(9, ghost.emphasisFlags.count { it and 4 != 0 })
        assertEquals(baseline.meshVersion, ghost.meshVersion)
        assertFalse(baseline.models.contentEquals(ghost.models))
        assertEquals(CubeState.SOLVED.toFacelets(), cube.renderedFacelets())

        rule.runOnIdle {
            cube.holdForCommit()
            val held = checkNotNull(cube.glSnapshot)
            assertArrayEquals(ghost.models, held.models, 0f)
            assertTrue(held.emphasisFlags.none { it and 4 != 0 })
        }
        rule.waitForIdle()
        val looper = shadowOf(Looper.getMainLooper())
        looper.idleFor(Duration.ofMillis(Cube3DRenderer.HOLD_TIMEOUT_MILLIS / 2))
        assertArrayEquals(ghost.models, checkNotNull(cube.glSnapshot).models, 0f)
        looper.idleFor(Duration.ofMillis(Cube3DRenderer.HOLD_TIMEOUT_MILLIS / 2))
        assertArrayEquals(baseline.models, checkNotNull(cube.glSnapshot).models, 0f)
        assertEquals(CubeState.SOLVED.toFacelets(), cube.renderedFacelets())
    }

    @Test fun snapNowWhileContentIsNotComposedPublishesNoTurn() {
        val cube = Cube3DRenderer()
        var shown by mutableStateOf(true)
        rule.setContent { if (shown) cube.Content(RenderStyle(), Modifier.size(300.dp)) }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val first = CubeState.SOLVED.apply(allMoves.first())
        val second = first.apply(allMoves.first())
        rule.runOnIdle {
            cube.submit(
                listOf(
                    PresentationItem.Animate(allMoves.first(), 1, first.toFacelets()),
                    PresentationItem.Animate(allMoves.first(), 2, second.toFacelets()),
                ),
            )
        }
        rule.mainClock.advanceTimeBy(50)
        rule.runOnIdle { shown = false }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        // Leaving mid-turn with another turn waiting keeps the last presented turn published.
        assertEquals(1L, cube.presentedRevision)

        val target = CubeState.SOLVED.toFacelets()
        rule.runOnIdle { cube.snapNow(target) }

        assertEquals(PresentedFrame(target, null), cube.presentedFrame)
    }

    // GH #557: a Snap applied while more items wait does not keep the earlier turn over the snapped cube.
    @Test fun aQueuedSnapNeverShowsWithTheEarlierTurn() {
        val cube = Cube3DRenderer()
        rule.setContent { cube.Content(RenderStyle(false), Modifier.size(300.dp)) }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val first = CubeState.SOLVED.apply(allMoves[0])
        val snapped = CubeState.SOLVED.apply(allMoves[3])
        val last = snapped.apply(allMoves[6])
        rule.runOnIdle {
            cube.submit(
                listOf(
                    PresentationItem.Animate(allMoves[0], 1, first.toFacelets()),
                    PresentationItem.Snap(2, snapped.toFacelets()),
                    PresentationItem.Animate(allMoves[6], 3, last.toFacelets()),
                ),
            )
        }
        var sawSnapped = false
        repeat(60) {
            rule.mainClock.advanceTimeByFrame()
            rule.runOnIdle {
                val frame = cube.presentedFrame
                if (frame.facelets == snapped.toFacelets()) {
                    sawSnapped = true
                    assertEquals(3L, frame.revision)
                }
            }
        }
        assertTrue(sawSnapped)
        assertEquals(PresentedFrame(last.toFacelets(), null), cube.presentedFrame)
        rule.mainClock.autoAdvance = true
    }

    @Test fun exposesLocalizedStateDerivedDescription() {
        val cube = Cube3DRenderer()
        rule.setContent { cube.Content(RenderStyle(false), Modifier.size(300.dp)) }
        rule.waitForIdle()

        fun config() = rule.onNodeWithTag("cube3d").fetchSemanticsNode().config
        assertEquals(listOf("Cube, White on top, Green in front"), config()[SemanticsProperties.ContentDescription])
        assertEquals("Solved", config()[SemanticsProperties.StateDescription])
        val move = allMoves.first()
        rule.runOnIdle { cube.submit(listOf(PresentationItem.Snap(1, CubeState.SOLVED.apply(move).toFacelets()))) }
        rule.waitForIdle()
        assertEquals("Not solved", config()[SemanticsProperties.StateDescription])
    }

    @Test fun descriptionReachesTheAccessibilityTreeAsOneFocusableNodeSolvedAndScrambled() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).apply {
            setEnabled(true)
            setTouchExplorationEnabled(true)
            setEnabledAccessibilityServiceList(listOf(AccessibilityServiceInfo()))
        }
        val cube = Cube3DRenderer()
        lateinit var host: View
        rule.setContent {
            host = LocalView.current
            cube.Content(RenderStyle(false), Modifier.size(300.dp))
        }
        rule.waitForIdle()

        // Expected text comes from resources and the drawn facelets (U center 4, F center 22).
        fun describe(facelets: Facelets) =
            app.getString(
                R.string.cube_description,
                app.getString(colorName(facelets.colors[4])),
                app.getString(colorName(facelets.colors[22])),
            )
        assertSpoken(host, describe(cube.renderedFacelets()), app.getString(R.string.cube_state_solved))
        val scrambled = CubeState.SOLVED.apply(allMoves.take(19)).toFacelets()
        rule.runOnIdle { cube.submit(listOf(PresentationItem.Snap(19, scrambled))) }
        rule.waitForIdle()
        assertEquals(scrambled, cube.renderedFacelets())
        assertSpoken(host, describe(scrambled), app.getString(R.string.cube_state_unsolved))
    }

    @Test fun facesActionTogglesAndResetsWhenDrawnFaceletsChange() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).apply {
            setEnabled(true)
            setTouchExplorationEnabled(true)
            setEnabledAccessibilityServiceList(listOf(AccessibilityServiceInfo()))
        }
        val cube = Cube3DRenderer()
        lateinit var host: View
        rule.setContent {
            host = LocalView.current
            cube.Content(RenderStyle(), Modifier.size(300.dp), summary = "White cross solved")
        }
        rule.waitForIdle()
        assertSpoken(host, "White cross solved", "Solved")

        fun config() = rule.onNodeWithTag("cube3d").fetchSemanticsNode().config

        fun toggle(label: String) {
            val id = rule.onNodeWithTag("cube3d").fetchSemanticsNode().id
            rule.runOnIdle {
                val provider = host.accessibilityNodeProvider!!
                val info = provider.createAccessibilityNodeInfo(id)!!
                val action = info.actionList.single { it.label?.toString() == label }
                assertTrue(provider.performAction(id, action.id, null))
            }
            rule.waitForIdle()
        }
        assertEquals(null, config().getOrNull(SemanticsProperties.LiveRegion))
        toggle("Read faces")
        val names = listOf("Up" to "white", "Right" to "red", "Front" to "green", "Down" to "yellow", "Left" to "orange", "Back" to "blue")
        val expected = names.joinToString(" ") { (face, color) -> "$face face: ${List(9) { color }.joinToString(", ")}." }
        assertEquals(listOf(expected), config()[SemanticsProperties.ContentDescription])
        assertEquals(androidx.compose.ui.semantics.LiveRegionMode.Polite, config()[SemanticsProperties.LiveRegion])
        val faceNodeId = rule.onNodeWithTag("cube3d").fetchSemanticsNode().id
        rule.runOnIdle {
            val info = host.accessibilityNodeProvider!!.createAccessibilityNodeInfo(faceNodeId)!!
            assertEquals(expected, info.contentDescription.toString())
            assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, info.liveRegion)
        }
        toggle("Read summary")
        assertSpoken(host, "White cross solved", "Solved")
        assertEquals(null, config().getOrNull(SemanticsProperties.LiveRegion))
        toggle("Read faces")
        rule.runOnIdle { cube.submit(listOf(PresentationItem.Snap(1, CubeState.SOLVED.apply(allMoves.first()).toFacelets()))) }
        rule.waitForIdle()
        assertSpoken(host, "White cross solved", "Not solved")
        assertEquals(null, config().getOrNull(SemanticsProperties.LiveRegion))
        assertEquals("Read faces", config()[androidx.compose.ui.semantics.SemanticsActions.CustomActions].single().label)

        // A turned cube reads each face's own nine stickers, row-major, not its center color nine times.
        val turnR = (Notation.parse("R") as NotationResult.Parsed).moves.single()
        rule.runOnIdle { cube.submit(listOf(PresentationItem.Snap(2, CubeState.SOLVED.apply(turnR).toFacelets()))) }
        rule.waitForIdle()
        toggle("Read faces")
        val afterR =
            listOf(
                "Up face: white, white, green, white, white, green, white, white, green.",
                "Right face: red, red, red, red, red, red, red, red, red.",
                "Front face: green, green, yellow, green, green, yellow, green, green, yellow.",
                "Down face: yellow, yellow, blue, yellow, yellow, blue, yellow, yellow, blue.",
                "Left face: orange, orange, orange, orange, orange, orange, orange, orange, orange.",
                "Back face: white, blue, blue, white, blue, blue, white, blue, blue.",
            ).joinToString(" ")
        rule.runOnIdle {
            val info = host.accessibilityNodeProvider!!.createAccessibilityNodeInfo(rule.onNodeWithTag("cube3d").fetchSemanticsNode().id)!!
            assertEquals(afterR, info.contentDescription.toString())
        }
    }

    /** Asserts what TalkBack actually gets: the platform node tree and touch-explore hit testing. */
    private fun assertSpoken(
        host: View,
        description: String,
        state: String,
    ) {
        // Walk the platform tree from the host the way TalkBack does; semantics on an interop node are
        // replaced by its holder View and never show up here.
        val reachable =
            rule.runOnIdle {
                val provider = host.accessibilityNodeProvider!!
                // getChildId is @hide; it packs (virtualId shl 32) | hostViewId.
                val childId = AccessibilityNodeInfo::class.java.getMethod("getChildId", Int::class.javaPrimitiveType)
                val found = mutableListOf<AccessibilityNodeInfo>()
                val pending = ArrayDeque(listOf(AccessibilityNodeProvider.HOST_VIEW_ID))
                while (pending.isNotEmpty()) {
                    val info = provider.createAccessibilityNodeInfo(pending.removeFirst()) ?: continue
                    found += info
                    repeat(info.childCount) { i ->
                        val virtualId = ((childId.invoke(info, i) as Long) shr 32).toInt()
                        if (virtualId != AccessibilityNodeProvider.HOST_VIEW_ID) pending += virtualId
                    }
                }
                found
            }
        val cubeNodes = reachable.filter { it.contentDescription?.toString() == description }
        assertEquals(1, cubeNodes.size)
        val info = cubeNodes.single()
        assertTrue(description.isNotBlank() && description.length <= MAX_SPOKEN)
        assertTrue(info.isScreenReaderFocusable)
        assertTrue(info.isVisibleToUser)
        assertEquals(state, info.stateDescription?.toString())
        // Touch exploration: a hover over the cube must land on that Compose node. If it hits the
        // embedded GL view instead, Compose hands it to the View system and TalkBack stays silent.
        val center = Rect().also { info.getBoundsInScreen(it) }
        val hover =
            MotionEvent.obtain(0, 0, MotionEvent.ACTION_HOVER_ENTER, center.exactCenterX(), center.exactCenterY(), 0).apply {
                source = InputDevice.SOURCE_TOUCHSCREEN
            }
        assertTrue(rule.runOnIdle { host.dispatchGenericMotionEvent(hover) })
        hover.recycle()
    }

    @Test fun arrowLabelStaysInsideTheStageAtALargeFontScaleNearTheEdge() {
        val move = (Notation.parse("B'") as NotationResult.Parsed).moves.single()
        var label = IntSize.Zero
        var sidePx = 0f
        var gap = 0f
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                CubentiaTheme {
                    label =
                        rememberTextMeasurer().measure(Notation.format(move), CubentiaTheme.textStyles.notation).size
                    with(LocalDensity.current) {
                        sidePx = 300.dp.toPx()
                        gap = 8.dp.toPx()
                    }
                }
            }
        }
        rule.waitForIdle()
        // Robolectric measures the scaled line height but no glyph advances, so give each glyph a
        // line-height width, as wide as enlarged notation renders on a device.
        label = IntSize(label.height * Notation.format(move).length, label.height)
        val stage = Size(sidePx, sidePx)
        val pose = ViewPose(sidePx.toInt(), sidePx.toInt(), ViewOrbit.DEFAULT.eye())
        val tip = pose.project(MoveArrow.arc(move, ViewOrbit.DEFAULT.eye()).last()).let { Offset(it.x.toFloat(), it.y.toFloat()) }
        // The tip sits near the right edge: a label placed past it would leave the stage.
        assertTrue(tip.x + gap + label.width > stage.width)
        val topLeft = MoveArrowGeometry.arrowLabelTopLeft(tip, label, stage, gap)
        assertTrue(topLeft.x >= 0f && topLeft.y >= 0f)
        assertTrue(topLeft.x + label.width <= stage.width && topLeft.y + label.height <= stage.height)
        // Inward beside the tip: left of it, not over it.
        assertTrue(topLeft.x + label.width <= tip.x)
        // Every edge clamps, and a label larger than the stage pins to its top-left.
        assertEquals(Offset(10f, 0f), MoveArrowGeometry.arrowLabelTopLeft(Offset(2f, -40f), IntSize(30, 20), Size(100f, 100f), 8f))
        assertEquals(Offset(0f, 80f), MoveArrowGeometry.arrowLabelTopLeft(Offset(60f, 140f), IntSize(80, 20), Size(100f, 100f), 8f))
        assertEquals(Offset(0f, 0f), MoveArrowGeometry.arrowLabelTopLeft(Offset(60f, 50f), IntSize(300, 200), Size(100f, 100f), 8f))
    }

    @Test fun `arrow stays a curve with its direction of travel when the camera lies in the turn plane`() {
        // E from a level camera, U from eye height 1 (the U layer's plane) and x from a camera in x = 0.
        val cases =
            listOf(
                SliceTurn(Slice.E, Turn.CLOCKWISE) to ViewOrbit(0.0, 0.0).eye(),
                FaceTurn(Face.U, Turn.COUNTERCLOCKWISE) to Vector3(3.0, 1.0, 8.0),
                CubeRotation(Axis.X, Turn.CLOCKWISE) to Vector3(0.0, 4.0, 8.0),
            )
        cases.forEach { (move, eye) ->
            val pose = ViewPose(300, 300, eye)
            val plain = MoveArrow.arc(move, eye).map { pose.project(it) }
            // Reproduces the defect: the plain projection is a straight line.
            assertTrue("$move plain", MoveArrowGeometry.curvature(plain) < 1e-6)
            val drawn = MoveArrowGeometry.arrowPoints(move, pose)
            val screen = drawn.map { ScreenPoint(it.x.toDouble(), it.y.toDouble()) }
            assertTrue("$move curved", MoveArrowGeometry.curvature(screen) >= MoveArrowGeometry.MIN_ARC_CURVATURE)
            // Same start and tip, and every step still advances from start toward the tip.
            assertEquals(plain.first().x, screen.first().x, 1e-3)
            assertEquals(plain.first().y, screen.first().y, 1e-3)
            assertEquals(plain.last().x, screen.last().x, 1e-3)
            assertEquals(plain.last().y, screen.last().y, 1e-3)
            val cx = plain.last().x - plain.first().x
            val cy = plain.last().y - plain.first().y
            screen.zipWithNext().forEach { (a, b) -> assertTrue("$move forward", (b.x - a.x) * cx + (b.y - a.y) * cy > 0) }
        }
        // Off the plane the arc is drawn exactly as projected.
        listOf(FaceTurn(Face.R, Turn.CLOCKWISE), FaceTurn(Face.U, Turn.CLOCKWISE), SliceTurn(Slice.E, Turn.CLOCKWISE)).forEach { move ->
            val eye = ViewOrbit.DEFAULT.eye()
            val pose = ViewPose(300, 300, eye)
            val plain = MoveArrow.arc(move, eye).map { pose.project(it).let { p -> Offset(p.x.toFloat(), p.y.toFloat()) } }
            assertEquals(plain, MoveArrowGeometry.arrowPoints(move, pose))
        }
    }

    @Test fun moveArrowHasACasedFilledArrowheadOfTheDesignedSize() {
        assertEquals(18.dp, MoveArrowGeometry.ARROWHEAD_LENGTH)
        assertEquals(9.dp, MoveArrowGeometry.ARROWHEAD_HALF_WIDTH)
        assertTrue(MoveArrowGeometry.ARROW_CASING > 0.dp)
        assertEquals(0.6f, MoveArrowGeometry.GHOST_ARROW_ALPHA)
        assertEquals(CubeTokens.stickerHighlight, MoveArrowGeometry.arrowColors().fill)
        assertEquals(CubeTokens.cubieBody, MoveArrowGeometry.arrowColors().casing)

        // A head pointing along +x from a tip at (100, 50): apex on the tip, base 18 back, corners 9 either side.
        val tip = Offset(100f, 50f)
        val head = MoveArrowGeometry.arrowhead(tip, Offset(1f, 0f), 18f, 9f)
        assertEquals(3, head.size)
        assertEquals(tip, head[0])
        val baseMid = (head[1] + head[2]) / 2f
        assertEquals(82f, baseMid.x, 1e-4f)
        assertEquals(50f, baseMid.y, 1e-4f)
        assertEquals(9f, (head[1] - baseMid).getDistance(), 1e-4f)
        assertEquals(9f, (head[2] - baseMid).getDistance(), 1e-4f)
        assertEquals(0f, (head[1] - baseMid).x, 1e-4f)
        assertEquals(-(head[1] - baseMid).y, (head[2] - baseMid).y, 1e-4f)
    }

    @Test fun arrowCutEndsAtTheAnimatedTip() {
        val points = (0..4).map { Offset(10f * it, 0f) }
        // Progress 0: just the start.
        assertEquals(listOf(points.first()), MoveArrowGeometry.arrowCut(points, 0f))
        // Progress 0.55 is position 2.2: the first three points, then a tip a fifth of the way to the fourth.
        val partway = MoveArrowGeometry.arrowCut(points, 0.55f)
        assertEquals(points.subList(0, 3), partway.subList(0, 3))
        assertEquals(4, partway.size)
        assertEquals(22f, partway.last().x, 1e-3f)
        assertEquals(0f, partway.last().y, 1e-3f)
        // Progress 1: the whole arc, its last point the tip.
        assertEquals(points, MoveArrowGeometry.arrowCut(points, 1f))
    }

    @Test fun pointBackMeasuresArcLengthAlongACurveAndClampsAtTheStart() {
        // A half circle of radius 50 in 64 steps, ending at angle 0.
        val radius = 50f
        val steps = 64
        val arc =
            (0..steps).map { i ->
                val angle = Math.PI * (steps - i) / steps
                Offset(radius * kotlin.math.cos(angle).toFloat(), radius * kotlin.math.sin(angle).toFloat())
            }
        val stepLength = (arc[1] - arc[0]).getDistance()
        // Four whole steps back along the arc lands on the fourth point back, not on a chord.
        val back = MoveArrowGeometry.pointBack(arc, 4 * stepLength)
        assertEquals(arc[steps - 4].x, back.x, 1e-3f)
        assertEquals(arc[steps - 4].y, back.y, 1e-3f)
        // Half a step back sits halfway along the last segment.
        val half = MoveArrowGeometry.pointBack(arc, stepLength / 2)
        val expected = (arc[steps - 1] + arc[steps]) / 2f
        assertEquals(expected.x, half.x, 1e-3f)
        assertEquals(expected.y, half.y, 1e-3f)
        // Arc length differs from chord length: a quarter-circle's worth of arc length is a quarter turn back.
        val quarter = MoveArrowGeometry.pointBack(arc, (Math.PI * radius / 2).toFloat())
        assertEquals(0f, quarter.x, 0.05f)
        assertEquals(radius, quarter.y, 0.05f)
        // Past the whole arc it clamps at the first point.
        assertEquals(arc.first(), MoveArrowGeometry.pointBack(arc, 10_000f))
        // The trim ends where pointBack lands and keeps every earlier point.
        val trimmed = MoveArrowGeometry.trimBack(arc, 4 * stepLength)
        assertEquals(arc.subList(0, steps - 4), trimmed.subList(0, steps - 4))
        assertEquals(back, trimmed.last())
        assertEquals(listOf(arc.first()), MoveArrowGeometry.trimBack(arc, 10_000f))
    }

    private companion object {
        const val MAX_SPOKEN = 120
    }
}
