package dev.cubentia.app

import dev.cubentia.app.camera.StickerCenterDetection
import dev.cubentia.app.camera.StickerCenterDetector
import dev.cubentia.app.camera.YuvFrame
import dev.cubentia.app.camera.YuvPlane
import dev.cubentia.app.camera.continuous.ContinuousScanPipeline
import dev.cubentia.app.camera.continuous.PipelineEngine
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.recognition.continuous.ContinuousScanSnapshot
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionJson
import dev.cubentia.domain.recognition.continuous.session.readFrames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog
import java.io.File
import java.nio.ByteBuffer

/** GH #405, #497: the production engine writes the mapper's unread slots to logcat. */
@RunWith(RobolectricTestRunner::class)
class ScanEngineUnreadWiringTest {
    @Before fun clear() {
        ShadowLog.clear()
        ScanDiagnostics.resetQuickScanUnread()
    }

    private val noPeaks =
        object : StickerCenterDetector {
            override val unavailable = false

            override fun detect(
                frame: YuvFrame,
                rotationDegrees: Int,
                viewWidth: Int,
                viewHeight: Int,
            ) = StickerCenterDetection.EMPTY
        }

    private val frame =
        ByteBuffer.allocate(64 * 48).let { y ->
            val uv = ByteBuffer.allocate(32 * 24)
            YuvFrame(y = YuvPlane(y, 64, 1), u = YuvPlane(uv, 32, 1), v = YuvPlane(uv, 32, 1), left = 0, top = 0, right = 64, bottom = 48)
        }

    private fun lines() = ShadowLog.getLogsForTag(ScanDiagnostics.TAG).map { it.msg }.filter { it.startsWith("quickScan unread ") }

    /**
     * Feeds the engine's mapper the checked-in synthetic session until [stop] holds, then runs one frame through the engine
     * itself (with no detection, so the map stays as it is) and returns that frame's snapshot. Once five sides are mapped
     * only centres are read, so the sixth side maps with its other stickers still unread.
     */
    private fun engineFrameAfter(stop: (ContinuousScanSnapshot) -> Boolean): ContinuousScanSnapshot {
        val pipeline = ContinuousScanPipeline(noPeaks)
        val engine = PipelineEngine(pipeline)
        val frames = ContinuousSessionJson.readFrames(File("../Fixtures/continuous/synthetic-complete-v1"))
        var mapped = 0
        val reached =
            frames.filterNot { it.skipped }.any { recorded ->
                val observations =
                    recorded.observations.map { observation ->
                        val read = observation.toDomain()
                        if (mapped <
                            5
                        ) {
                            read
                        } else {
                            read.copy(cellQualities = read.cellQualities.mapIndexed { i, q -> if (i == 4) q else 0.0 })
                        }
                    }
                val snapshot =
                    pipeline.mapper.processFrame(recorded.frameIndex, observations, frameIntervalMs = recorded.frameIntervalMs)
                mapped = maxOf(mapped, snapshot.mappedFacesCount)
                stop(snapshot)
            }
        assertTrue("the synthetic session never reached the wanted state", reached)
        return engine.processFrame(frame, 90, 1080, 1920).snapshot
    }

    @Test fun `an anchored six-face scan with unread stickers logs them through the engine`() {
        val snapshot =
            engineFrameAfter {
                it is ContinuousScanSnapshot.Scanning && it.globalAnchored && it.mappedFacesCount == Face.entries.size
            }
        assertTrue(snapshot is ContinuousScanSnapshot.Scanning)
        val line = lines().single()
        assertTrue(line, line.startsWith("quickScan unread frame=${snapshot.frameIndex} committed=${snapshot.committedCount} "))
        val unread = 54 - snapshot.committedCount
        assertEquals(line, unread, line.substringAfter(" slots=").split(Regex(",(?=[URFDLB][0-8]:)")).size)
    }

    @Test fun `a scan with fewer than six faces logs nothing through the engine`() {
        val snapshot = engineFrameAfter { it.globalAnchored && it.mappedFacesCount in 3..5 }
        assertTrue(snapshot.mappedFacesCount < Face.entries.size)
        assertEquals(emptyList<String>(), lines())
    }
}
