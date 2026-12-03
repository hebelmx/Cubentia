package dev.cubentia.app.render

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.util.Log
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.cubentia.app.R
import dev.cubentia.app.render.gl.CubeGlRenderer
import dev.cubentia.app.render.gl.GlSnapshot
import dev.cubentia.app.render.gl.GlyphAtlas
import dev.cubentia.app.ui.theme.CubeTokens
import dev.cubentia.domain.appearance.StickerAppearance
import dev.cubentia.domain.cube.CubeGeometry
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.FaceTurn
import dev.cubentia.domain.cube.Turn
import dev.cubentia.domain.input.DragPreview
import dev.cubentia.domain.input.Vector3
import dev.cubentia.domain.input.ViewPose
import dev.cubentia.domain.predicate.Piece
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt
import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.Color as ComposeColor

/**
 * The drag-ghost outline read back from GL pixels (#504). The snapshot comes from the production drag path
 * ([Cube3DRenderer.beginDrag] and [Cube3DRenderer.showPreview]); the production [CubeGlRenderer] and shaders then draw it
 * on an off-screen surface seen straight onto the front face. Ghost layers are drawn at 0 degrees, so the same sample
 * points compare the ghost, plain and highlighted renders.
 */
@RunWith(AndroidJUnit4::class)
class CubeGhostOutlinePixelTest {
    @get:Rule val rule = createComposeRule()

    private val renderer = Cube3DRenderer()

    @Test
    fun frontFaceGhostDrawsTheOutlineAndNeverPulses() {
        val facelets = CubeState.SOLVED.toFacelets()
        val pieces = (0 until facelets.colors.size).mapNotNull { Piece.at(facelets, it) }.toSet()
        val noHighlight = NetEmphasis(lit = pieces, highlighted = emptySet(), pulse = 1f)
        var emphasis by mutableStateOf(noHighlight)
        rule.setContent { renderer.Content(RenderStyle(), Modifier.size(300.dp), emphasis = emphasis) }
        rule.waitForIdle()
        val plain = snapshot()

        rule.runOnIdle {
            renderer.beginDrag()
            renderer.showPreview(DragPreview.Active(FaceTurn(Face.F, Turn.CLOCKWISE), 0.0), Offset.Zero)
        }
        rule.waitForIdle()
        val ghost = snapshot()
        assertEquals(1f, ghost.pulse)
        assertTrue("no ghost layer", ghost.emphasisFlags.any { it == PREVIEW })
        assertTrue("only the preview flag", ghost.emphasisFlags.all { it == 0 || it == PREVIEW })

        // Every sticker seen from the front is in the F layer, so a second ghost has front stickers in and out of its layer.
        rule.runOnIdle {
            renderer.beginDrag()
            renderer.showPreview(DragPreview.Active(FaceTurn(Face.R, Turn.CLOCKWISE), 0.0), Offset.Zero)
        }
        rule.waitForIdle()
        val rightGhost = snapshot()
        assertTrue("no R ghost layer", rightGhost.emphasisFlags.any { it == PREVIEW })

        rule.runOnIdle {
            renderer.cancelPreview(animated = false)
            emphasis = noHighlight.copy(highlighted = setOf(checkNotNull(Piece.at(facelets, EDGE_STICKER))))
        }
        rule.waitForIdle()
        val control = snapshot()

        val pose = ViewPose(SIDE, SIDE, EYE)
        val frames =
            render(listOf("plain" to plain, "ghost" to ghost, "highlight-pulse" to control, "ghost-other-layer" to rightGhost))
        val (plainFrame, ghostFrame, controlFrame, rightFrame) = frames

        // The top middle sticker of the front face: an edge piece, which the control highlights.
        val center = Vector3(0.0, 1.0, LIFT)
        val middle = pose.project(center)
        val halfPx = pose.project(center + Vector3(STICKER_HALF, 0.0, 0.0)).x - middle.x
        val dp = ghost.pxPerDp.toDouble()

        fun edges(
            insetDp: Double,
            at: Vector3 = center,
        ): List<Pair<Int, Int>> {
            val reach = halfPx - insetDp * dp
            val sticker = pose.project(at)
            return listOf(0.0 to -reach, 0.0 to reach, -reach to 0.0, reach to 0.0).map { (x, y) ->
                (sticker.x + x).toInt() to (sticker.y + y).toInt()
            }
        }
        val centerPixel = middle.x.roundToInt() to middle.y.roundToInt()
        val fill = plainFrame.at(centerPixel)
        Log.i(TAG, "pxPerDp=$dp stickerHalfPx=$halfPx center plain=${fill.hex()} ghost=${ghostFrame.at(centerPixel).hex()}")
        Log.i(TAG, "highlight-pulse center=${controlFrame.at(centerPixel).hex()}")
        Log.i(TAG, "ghost outline=${edges(OUTLINE_DP).map { ghostFrame.at(it).hex() }}")
        Log.i(TAG, "ghost inner=${edges(INNER_DP).map { ghostFrame.at(it).hex() }}")

        // The plain render shows a lit sticker fill where the ghost draws its outline.
        val lit = ComposeColor(StickerAppearance.of(facelets.colors[EDGE_STICKER]).fill)
        assertTrue("plain center ${fill.hex()} is not the front fill", fill.near(lit, LIGHTING_TOLERANCE))
        (edges(OUTLINE_DP) + edges(INNER_DP)).forEach { assertColor("plain", it, plainFrame, fill) }

        edges(OUTLINE_DP).forEach { assertColor("ghost outline", it, ghostFrame, CubeTokens.stickerHighlight) }
        edges(INNER_DP).forEach { assertColor("ghost inner stroke", it, ghostFrame, CubeTokens.cubieBody) }
        assertColor("ghost center never pulses", centerPixel, ghostFrame, fill)

        // The R ghost outlines the right middle front sticker, and leaves the top middle one outside its layer plain.
        val inside = Vector3(1.0, 0.0, LIFT)
        Log.i(TAG, "R ghost inside outline=${edges(OUTLINE_DP, inside).map { rightFrame.at(it).hex() }}")
        Log.i(TAG, "R ghost outside outline=${edges(OUTLINE_DP).map { rightFrame.at(it).hex() }}")
        edges(OUTLINE_DP, inside).forEach { assertColor("R ghost outline", it, rightFrame, CubeTokens.stickerHighlight) }
        edges(INNER_DP, inside).forEach { assertColor("R ghost inner stroke", it, rightFrame, CubeTokens.cubieBody) }
        (edges(OUTLINE_DP) + edges(INNER_DP)).forEach { assertColor("outside the R ghost", it, rightFrame, fill) }

        // The same pulse does tint a highlighted sticker, so the unchanged ghost center is meaningful.
        assertTrue("the control center is not tinted", !controlFrame.at(centerPixel).near(fill, TINT_MINIMUM))
    }

    private fun snapshot(): GlSnapshot = rule.runOnIdle { checkNotNull(renderer.glSnapshot) }

    private fun assertColor(
        what: String,
        point: Pair<Int, Int>,
        frame: Bitmap,
        expected: ComposeColor,
    ) {
        val actual = frame.at(point)
        assertTrue("$what at $point: expected ${expected.hex()}, drew ${actual.hex()}", actual.near(expected, TOLERANCE))
    }

    /** Draws each named snapshot with one production GL renderer on a pbuffer; rows are returned top-down. */
    private fun render(snapshots: List<Pair<String, GlSnapshot>>): List<Bitmap> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        fun shader(id: Int) =
            context.resources
                .openRawResource(id)
                .bufferedReader()
                .use { it.readText() }
        val egl = Pbuffer(SIDE)
        try {
            Log.i(TAG, "GL_RENDERER=${GLES30.glGetString(GLES30.GL_RENDERER)} GL_VERSION=${GLES30.glGetString(GLES30.GL_VERSION)}")
            val gl = CubeGlRenderer(GlyphAtlas.create(context), shader(R.raw.cube_vertex), shader(R.raw.cube_fragment))
            gl.eye = EYE
            gl.onSurfaceCreated(null, null)
            gl.onSurfaceChanged(null, SIDE, SIDE)
            return snapshots.map { (name, snapshot) ->
                gl.snapshot = snapshot
                gl.onDrawFrame(null)
                assertEquals(GLES30.GL_NO_ERROR, GLES30.glGetError())
                readPixels().also { save(name, it) }
            }
        } finally {
            egl.release()
        }
    }

    private fun readPixels(): Bitmap {
        val buffer = ByteBuffer.allocateDirect(SIDE * SIDE * BYTES_PER_PIXEL).order(ByteOrder.nativeOrder())
        GLES30.glReadPixels(0, 0, SIDE, SIDE, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buffer)
        val colors = IntArray(SIDE * SIDE)
        for (y in 0 until SIDE) {
            for (x in 0 until SIDE) {
                // GL rows run bottom-up.
                val at = ((SIDE - 1 - y) * SIDE + x) * BYTES_PER_PIXEL

                fun channel(i: Int) = buffer.get(at + i).toInt() and 0xFF
                colors[y * SIDE + x] = AndroidColor.rgb(channel(0), channel(1), channel(2))
            }
        }
        return Bitmap.createBitmap(colors, SIDE, SIDE, Bitmap.Config.ARGB_8888)
    }

    /** Keeps the render as evidence where the Gradle run collects additional test output. */
    private fun save(
        name: String,
        frame: Bitmap,
    ) {
        val directory = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        File(directory, "ghost-outline-$name.png").outputStream().use { frame.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A current OpenGL ES 3 context on an off-screen square surface of [side] pixels, with a depth buffer. */
    private class Pbuffer(
        side: Int,
    ) {
        private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        private val context: EGLContext
        private val surface: EGLSurface

        init {
            val version = IntArray(2)
            check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed" }
            val attributes =
                intArrayOf(
                    EGL14.EGL_RENDERABLE_TYPE,
                    EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                    EGL14.EGL_SURFACE_TYPE,
                    EGL14.EGL_PBUFFER_BIT,
                    EGL14.EGL_RED_SIZE,
                    8,
                    EGL14.EGL_GREEN_SIZE,
                    8,
                    EGL14.EGL_BLUE_SIZE,
                    8,
                    EGL14.EGL_DEPTH_SIZE,
                    16,
                    EGL14.EGL_NONE,
                )
            val configs = arrayOfNulls<EGLConfig>(1)
            val found = IntArray(1)
            check(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, found, 0) && found[0] > 0) { "no EGL config" }
            context =
                EGL14.eglCreateContext(
                    display,
                    configs[0],
                    EGL14.EGL_NO_CONTEXT,
                    intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE),
                    0,
                )
            check(context != EGL14.EGL_NO_CONTEXT) { "no EGL context" }
            surface =
                EGL14.eglCreatePbufferSurface(
                    display,
                    configs[0],
                    intArrayOf(EGL14.EGL_WIDTH, side, EGL14.EGL_HEIGHT, side, EGL14.EGL_NONE),
                    0,
                )
            check(surface != EGL14.EGL_NO_SURFACE) { "no EGL surface" }
            check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed" }
        }

        fun release() {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
        }
    }

    private fun Bitmap.at(point: Pair<Int, Int>) = ComposeColor(getPixel(point.first, point.second))

    private fun ComposeColor.near(
        other: ComposeColor,
        tolerance: Float,
    ) = maxOf(abs(red - other.red), abs(green - other.green), abs(blue - other.blue)) <= tolerance

    private fun ComposeColor.hex() = "#%02X%02X%02X".format((red * 255).roundToInt(), (green * 255).roundToInt(), (blue * 255).roundToInt())

    private companion object {
        const val TAG = "CubeGhostOutline"
        const val SIDE = 900
        const val BYTES_PER_PIXEL = 4
        const val PREVIEW = 4

        /** Facelet F2, the top middle sticker of the front face. */
        const val EDGE_STICKER = 19
        val EYE = Vector3(0.0, 0.0, 9.0)

        /** The front stickers' plane (the cubie at z = 1 plus the sticker lift) and half side. */
        val LIFT = 1.0 + CubeGeometry.STICKER_LIFT
        val STICKER_HALF = CubeGeometry.STICKER_HALF.toDouble()

        /** Sample depths inside the sticker edge: within the 3dp outline and within the 1dp inner stroke after it. */
        const val OUTLINE_DP = 1.5
        const val INNER_DP = 3.5
        const val TOLERANCE = 2f / 255f

        /** The front face's vertex lighting darkens a fill by under a tenth. */
        const val LIGHTING_TOLERANCE = 0.1f
        const val TINT_MINIMUM = 20f / 255f
    }
}
