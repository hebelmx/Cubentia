package dev.cubentia.app.render

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.Turn
import dev.cubentia.domain.cube.WideTurn
import dev.cubentia.domain.input.MoveIntent
import dev.cubentia.domain.input.Vector3
import dev.cubentia.domain.input.ViewPose
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A frozen two-finger drag (#504): an event holding neither of the pair's pointers cancels it. Compose test input cannot
 * send such an event, so the production [cubeGestureInput] node is wrapped and the event is handed to it directly.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp")
class CubeGestureFrozenPairTest {
    @get:Rule val rule = createComposeRule()

    private val renderer = Cube3DRenderer()
    private val intents = mutableListOf<MoveIntent>()
    private val ticks = mutableListOf<HapticFeedbackType>()
    private val haptics =
        object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                ticks.add(hapticFeedbackType)
            }
        }
    private lateinit var gestureNode: ForwardingNode
    private lateinit var baseline: FloatArray

    @Test fun `an empty event while frozen cancels the previewed Move`() {
        previewAndFreeze()
        inject(PointerEvent(emptyList()))
        assertCancelled()
        stage().performTouchInput { up(1) }
        assertCancelled()
    }

    @Test fun `an event holding neither pointer of the frozen pair cancels the previewed Move`() {
        previewAndFreeze()
        val stranger =
            PointerInputChange(
                id = PointerId(STRANGER),
                uptimeMillis = 1_000,
                position = Offset(1f, 1f),
                pressed = true,
                previousUptimeMillis = 990,
                previousPosition = Offset(1f, 1f),
                previousPressed = true,
                isInitiallyConsumed = false,
            )
        inject(PointerEvent(listOf(stranger)))
        assertCancelled()
        stage().performTouchInput { up(1) }
        assertCancelled()
    }

    @Test fun `lifting the second finger of the frozen pair commits the previewed Move once`() {
        previewAndFreeze()
        stage().performTouchInput { up(1) }
        assertCommittedOnce()
    }

    @Test fun `the frozen pair also commits once when its first finger lifts last`() {
        previewAndFreeze(liftedFirst = 1)
        stage().performTouchInput { up(0) }
        assertCommittedOnce()
    }

    private fun stage() = rule.onNodeWithTag("gesture")

    private fun cube() = rule.onNodeWithTag("cube3d").fetchSemanticsNode().config

    /** Two parallel fingers preview wide R, then [liftedFirst] lifts and the other moves back: the pair stays frozen. */
    private fun previewAndFreeze(liftedFirst: Int = 0) {
        rule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides haptics) {
                val gestures =
                    cubeGestureInput(
                        renderer = renderer,
                        onMoveIntent = { intents.add(it) },
                        onDragStart = null,
                        freeViewRotation = false,
                        reduceMotion = false,
                    )

                @Suppress("UNCHECKED_CAST")
                val element = remember { ForwardingElement(gestures as ModifierNodeElement<Modifier.Node>) { gestureNode = it } }
                Box {
                    renderer.Content(RenderStyle(), Modifier.size(STAGE))
                    Box(Modifier.size(STAGE).testTag("gesture").then(element))
                }
            }
        }
        rule.waitForIdle()
        baseline = checkNotNull(renderer.glSnapshot).models
        val size = stage().fetchSemanticsNode().size
        val pose = ViewPose(size.width, size.height, renderer.orbit.eye())

        fun offset(point: Vector3) = pose.project(point).let { Offset(it.x.toFloat(), it.y.toFloat()) }
        val delta = Vector3(0.0, 0.7, 0.0)
        val starts = listOf(Vector3(1.0, 0.0, 1.5), Vector3(0.0, 0.0, 1.5))
        stage().performTouchInput {
            down(0, offset(starts[0]))
            down(1, offset(starts[1]))
            updatePointerTo(0, offset(starts[0] + delta))
            updatePointerTo(1, offset(starts[1] + delta))
            move()
        }
        assertEquals("r", cube()[PreviewedMoveKey].notation)
        val remaining = 1 - liftedFirst
        stage().performTouchInput {
            up(liftedFirst)
            moveTo(remaining, offset(starts[remaining]))
        }
        assertEquals("r", cube()[PreviewedMoveKey].notation)
        assertNotNull(cube()[RenderedStickersKey].firstOrNull { it.previewed })
        assertTrue(intents.isEmpty())
        assertTrue(ticks.isEmpty())
    }

    private fun inject(event: PointerEvent) {
        rule.runOnIdle {
            PointerEventPass.entries.forEach { gestureNode.onPointerEvent(event, it, gestureNode.bounds) }
        }
        rule.waitForIdle()
    }

    private fun assertCancelled() {
        rule.waitForIdle()
        assertTrue("committed $intents", intents.isEmpty())
        assertTrue("ticked $ticks", ticks.isEmpty())
        assertNull(cube().getOrNull(PreviewedMoveKey))
        assertTrue(cube()[RenderedStickersKey].none { it.previewed })
        val snapshot = checkNotNull(renderer.glSnapshot)
        assertTrue(snapshot.emphasisFlags.all { it == 0 })
        assertArrayEquals(baseline, snapshot.models, 0f)
    }

    private fun assertCommittedOnce() {
        rule.waitForIdle()
        assertEquals(listOf(MoveIntent(WideTurn(Face.R, Turn.CLOCKWISE))), intents)
        assertEquals(listOf(HapticFeedbackType.KeyboardTap), ticks)
    }

    private data class ForwardingElement(
        val inner: ModifierNodeElement<Modifier.Node>,
        val created: (ForwardingNode) -> Unit,
    ) : ModifierNodeElement<ForwardingNode>() {
        override fun create() = ForwardingNode(inner.create()).also(created)

        override fun update(node: ForwardingNode) = Unit
    }

    /** Passes every pointer event to the production node it delegates to. */
    private class ForwardingNode(
        production: Modifier.Node,
    ) : DelegatingNode(),
        PointerInputModifierNode {
        private val target = delegate(production) as PointerInputModifierNode
        var bounds = IntSize.Zero
            private set

        override fun onPointerEvent(
            pointerEvent: PointerEvent,
            pass: PointerEventPass,
            bounds: IntSize,
        ) {
            this.bounds = bounds
            target.onPointerEvent(pointerEvent, pass, bounds)
        }

        override fun onCancelPointerInput() = target.onCancelPointerInput()
    }

    private companion object {
        const val STRANGER = 99L
        val STAGE = 300.dp
    }
}
