package dev.cubentia.buildlogic.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DebugViewPolicyTest {
    @Test
    fun `names the debug-view package and its classes anywhere, and ignores the neutral port`() {
        val offending =
            listOf(
                "dev/cubentia/app/camera/DebugPeak.class",
                "dev/cubentia/app/camera/ContinuousDebugOverlay\$Companion.class",
                "dev/cubentia/app/camera/continuous/ModelInputThumbnail.class",
                "classes/dev/cubentia/app/camera/QuickScanDebugView.class",
                "dev/cubentia/app/camera/debugview/Anything.class",
                "dev\\cubentia\\app\\camera\\debugview\\Other.class",
            )
        val neutral =
            listOf(
                "dev/cubentia/app/camera/ContinuousFrameLayer.class",
                "dev/cubentia/app/camera/ContinuousFrameProbe.class",
                "dev/cubentia/app/camera/ContinuousFrameProbeFactory.class",
                "dev/cubentia/app/camera/ProbedContinuousFrame.class",
                "dev/cubentia/app/DebugOptions.class",
                "org/example/DebugPeak.class",
            )
        assertEquals(
            offending.sorted().map { "Non-debuggable variant contains debug-view class $it" },
            DebugViewPolicy.violations(offending + neutral),
        )
    }
}
