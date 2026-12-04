package dev.cubentia.app.render

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import dev.cubentia.app.ui.theme.CubeTokens
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.FaceTurn
import dev.cubentia.domain.cube.Turn
import dev.cubentia.domain.input.DragPreview
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt

/** [Cube3DRenderer.Content] draws the Move arrow overlay: the teaching arrow, and a drag preview's ghost. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w400dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Cube3DRendererArrowCaptureTest {
    @get:Rule val rule = createComposeRule()

    private lateinit var host: View

    @Test fun contentDrawsTheTeachingArrowAndAFadedPreviewArrowLabelledByTheFinger() {
        val cube = Cube3DRenderer()
        val move = FaceTurn(Face.R, Turn.CLOCKWISE)
        var arrow by mutableStateOf<FaceTurn?>(null)
        var dp = 0f
        rule.setContent {
            host = LocalView.current
            dp = with(LocalDensity.current) { 1.dp.toPx() }
            CubentiaTheme { cube.Content(RenderStyle(), Modifier.size(300.dp), arrow = arrow, reduceMotion = true) }
        }
        val bare = capture()
        rule.runOnIdle { arrow = move }
        val taught = capture()

        val points = MoveArrowGeometry.arrowPoints(move, cube.pose(bare.width, bare.height))
        val shaft = points[points.size / 2]
        assertTrue("no arrow without one", bare.at(shaft).alpha == 0f)
        taught.assertNear("teaching arrow fill", shaft, CubeTokens.stickerHighlight)
        // The finger rests in the stage's lower left, clear of the arrow and of its teaching label.
        val finger = Offset(20f * dp, 270f * dp)
        val byFinger = (finger.x + 8f * dp).roundToInt() until (finger.x + 40f * dp).roundToInt()
        val aroundFinger = (finger.y - 10f * dp).roundToInt() until (finger.y + 10f * dp).roundToInt()
        assertTrue("nothing by the finger before the drag", taught.changed(bare, byFinger, aroundFinger) == 0)

        rule.runOnIdle { cube.showPreview(DragPreview.Active(move, 45.0), finger) }
        val previewed = capture()

        // Nothing but the overlay draws on this stage in a software canvas, so the fade shows as alpha.
        previewed.assertNear("ghost arrow fill", shaft, CubeTokens.stickerHighlight.copy(alpha = MoveArrowGeometry.GHOST_ARROW_ALPHA))
        assertTrue("the preview's label is by the finger", previewed.changed(bare, byFinger, aroundFinger) > 0)
    }

    /**
     * The cube stage as the Compose view draws it into a software canvas. A window capture is not
     * possible here: Robolectric cannot screenshot a window holding the GL surface.
     */
    private fun capture(): PixelMap {
        rule.waitForIdle()
        val bounds = rule.onNodeWithTag("cube3d").fetchSemanticsNode().boundsInRoot
        return rule.runOnIdle {
            val window = Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888)
            host.draw(Canvas(window))
            Bitmap
                .createBitmap(window, bounds.left.toInt(), bounds.top.toInt(), bounds.width.toInt(), bounds.height.toInt())
                .asImageBitmap()
                .toPixelMap()
        }
    }

    private fun PixelMap.at(point: Offset): Color = this[point.x.roundToInt(), point.y.roundToInt()]

    private fun PixelMap.changed(
        from: PixelMap,
        xs: IntRange,
        ys: IntRange,
    ): Int = ys.sumOf { y -> xs.count { x -> this[x, y] != from[x, y] } }

    private fun PixelMap.assertNear(
        what: String,
        point: Offset,
        expected: Color,
    ) {
        val actual = at(point)
        val distance =
            abs(actual.red - expected.red) + abs(actual.green - expected.green) + abs(actual.blue - expected.blue) +
                abs(actual.alpha - expected.alpha)
        assertTrue("$what at $point: expected $expected, was $actual (distance $distance)", distance < 0.08f)
    }
}
