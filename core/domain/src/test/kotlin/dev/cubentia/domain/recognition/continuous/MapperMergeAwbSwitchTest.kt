package dev.cubentia.domain.recognition.continuous

import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionJson
import dev.cubentia.domain.recognition.continuous.session.readFrames
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.math.abs

/**
 * GitHub #498: the D2 switch at the log-AWB bound of the pending-to-master merge. With every switch on, D3 skips that call,
 * so only D2 without D3 reaches it. The D3 parity session merges at frame 87 with the summed log-AWB past 0.36.
 */
class MapperMergeAwbSwitchTest {
    private val session: File =
        generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "Fixtures/continuous/mapper-parity/pyspike-d3-regrip-cast-drift-v1") }
            .first { it.isDirectory }

    /** Master's log-AWB right after the session's first merge. */
    private fun logAwbAtMerge(mapper: ContinuousFaceletMapper): DoubleArray {
        for (frame in ContinuousSessionJson.readFrames(session)) {
            mapper.processFrame(frame.frameIndex, frame.observations.map { it.toDomain() }, frameIntervalMs = frame.frameIntervalMs)
            if (mapper.reappearanceMergeCount > 0) {
                assertEquals(MERGE_FRAME, frame.frameIndex)
                return mapper.masterLogAwb
            }
        }
        error("${session.name} never merges")
    }

    @Test
    fun `the D2 switch clips the merged log-AWB per channel`() {
        // Joint scaling keeps the zero mean; clipping one channel of a zero-mean vector loses it.
        val production = logAwbAtMerge(ContinuousFaceletMapper())
        assertEquals(BOUND, production.maxOf { abs(it) }, 1e-9)
        assertEquals(0.0, production.sum(), 1e-9)

        val clipped = logAwbAtMerge(ContinuousFaceletMapper(setOf(MapperDeviation.D2)))
        assertEquals(BOUND, clipped[0], 1e-9)
        assertEquals(-0.045145, clipped[1], 1e-6)
        assertEquals(-0.325291, clipped[2], 1e-6)
    }

    private companion object {
        const val MERGE_FRAME = 87
        const val BOUND = 0.36
    }
}
