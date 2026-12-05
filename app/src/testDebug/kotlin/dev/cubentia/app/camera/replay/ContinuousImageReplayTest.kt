package dev.cubentia.app.camera.replay

import dev.cubentia.app.camera.continuous.LiteRtStickerCenterDetector
import dev.cubentia.app.camera.continuous.StickerCenterInferenceSession
import dev.cubentia.app.camera.continuous.StickerCenterModelContract
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionManifest
import dev.cubentia.domain.recognition.continuous.session.SessionDevice
import dev.cubentia.domain.recognition.continuous.session.SessionGeometry
import dev.cubentia.domain.recognition.continuous.session.SessionModel
import dev.cubentia.domain.recognition.continuous.session.SessionOutcome
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** GH #497: the image replay reads a stored model input as the live pipeline decoded it. */
class ContinuousImageReplayTest {
    private val size = StickerCenterModelContract.INPUT_SIZE

    private val portrait =
        SessionGeometry(
            rotationDegrees = 90,
            analysisWidth = 1440,
            analysisHeight = 1080,
            cropLeft = 0,
            cropTop = 0,
            cropRight = 1440,
            cropBottom = 1080,
            uprightWidth = 1080,
            uprightHeight = 1440,
            letterboxScale = 256.0 / 1440,
            padLeft = 32,
            padTop = 0,
        )

    /** A model input with a grey image in columns [left, right) and black elsewhere. */
    private fun input(
        left: Int,
        right: Int,
    ) = ByteArray(StickerCenterModelContract.INPUT_BYTES) { i -> if ((i / 3) % size in left until right) 90 else 0 }

    /** A detector whose heatmap holds one peak per (x, y, score) in model-input pixels. */
    private fun detector(
        vararg peaks: Triple<Double, Double, Float>,
        seen: (ByteArray) -> Unit = {},
    ) = LiteRtStickerCenterDetector(
        loadModel = { ByteBuffer.allocateDirect(1) },
        openSession = {
            object : StickerCenterInferenceSession {
                override fun run(
                    input: ByteBuffer,
                    output: ByteBuffer,
                ) {
                    seen(ByteArray(input.remaining()).also { input.duplicate().get(it) })
                    val floats = output.order(ByteOrder.nativeOrder()).asFloatBuffer()
                    for (i in 0 until StickerCenterModelContract.OUTPUT_FLOATS) floats.put(i, 0f)
                    val stride = StickerCenterModelContract.HEATMAP_STRIDE
                    peaks.forEach { (x, y, score) ->
                        val gx = (x / stride).toInt()
                        val gy = (y / stride).toInt()
                        val base = (gy * StickerCenterModelContract.HEATMAP_SIZE + gx) * 3
                        floats.put(base, score)
                        floats.put(base + 1, (x / stride - gx - 0.5).toFloat())
                        floats.put(base + 2, (y / stride - gy - 0.5).toFloat())
                    }
                }

                override fun close() = Unit
            }
        },
    )

    @Test
    fun `a peak in the letterbox padding is dropped before it counts toward the cap, as live decoding does`() {
        val detector = detector(Triple(238.0, 9.0, 0.9f), Triple(100.0, 101.0, 0.8f), Triple(223.0, 50.0, 0.7f))

        val peaks = ContinuousImageReplay.peaks(detector, input(32, 224), portrait, threshold = 0.25f, maxPeaks = 2)

        assertEquals(2, peaks.size)
        assertEquals(100.0, peaks[0].x, 1e-9)
        assertEquals(101.0, peaks[0].y, 1e-9)
        assertEquals(223.0, peaks[1].x, 1e-9)
    }

    @Test
    fun `a stored tracked-cube region fills the input and keeps its edge peaks`() {
        val detector = detector(Triple(238.0, 9.0, 0.9f))

        val peaks = ContinuousImageReplay.peaks(detector, input(0, size), portrait, threshold = 0.25f, maxPeaks = 64)

        assertEquals(238.0, peaks.single().x, 1e-9)
        assertEquals(9.0, peaks.single().y, 1e-9)
    }

    @Test
    fun `the stored model input reaches the model byte for byte`() {
        val stored = ByteArray(StickerCenterModelContract.INPUT_BYTES) { (it % 251).toByte() }
        var given: ByteArray? = null

        ContinuousImageReplay.peaks(detector(seen = { given = it }), stored, portrait, threshold = 0.25f, maxPeaks = 64)

        assertArrayEquals(stored, given)
    }

    @Test
    fun `builds from before the plateau dedup are excluded with the reason and later builds are replayed`() {
        val reason = ContinuousImageReplay.exclusionReason("b7db0fe5" + "0".repeat(32))

        assertNotNull(reason)
        assertEquals(true, reason!!.contains("08d95086"))
        assertNull(ContinuousImageReplay.exclusionReason("b790ea569e6714810bdaf294d47cb4a3ca0238be"))
        assertNull(ContinuousImageReplay.exclusionReason("unknown"))
    }

    @Test
    fun `a blanked repository copy is refused by name and the original recording is replayed`() {
        val recorded =
            ContinuousSessionManifest(
                sessionId = "20261205-120000-tb128xu",
                createdAt = "2026-12-05T12:00:00Z",
                device = SessionDevice("TB128XU", "LENOVO"),
                cube = "stla",
                lighting = "studio",
                model = SessionModel("model.tflite", "d18f", "2.3.2"),
                buildCommit = "c".repeat(40),
                frameCount = 1,
                framesWithObservations = 1,
                imageEvery = 3,
                imageFrames = 1,
                outcome = SessionOutcome.PARTIAL,
            )

        assertNull(ContinuousImageReplay.exclusionReason(recorded))
        val reason = ContinuousImageReplay.exclusionReason(recorded.copy(imagesBlankedOutsidePreview = true))
        assertEquals(true, checkNotNull(reason).contains("blanked outside the preview"))
    }
}
