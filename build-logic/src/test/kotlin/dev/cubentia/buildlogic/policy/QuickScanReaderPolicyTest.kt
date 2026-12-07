package dev.cubentia.buildlogic.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class QuickScanReaderPolicyTest {
    @Test
    fun `the debug build runs the free-order reader`() {
        assertEquals("FREE_ORDER", QuickScanReaderPolicy.forBuildType("debug"))
    }

    @Test
    fun `release and every other build type keep the continuous mapper`() {
        for (buildType in FeatureFlagLevels.byBuildType.keys - "debug") {
            assertEquals("CONTINUOUS", QuickScanReaderPolicy.forBuildType(buildType), buildType)
        }
        assertEquals("CONTINUOUS", QuickScanReaderPolicy.forBuildType("release"))
    }

    @Test
    fun `the Gradle property chooses the reader of the debug build only`() {
        assertEquals("CONTINUOUS", QuickScanReaderPolicy.forBuildType("debug", "CONTINUOUS"))
        assertEquals("FREE_ORDER", QuickScanReaderPolicy.forBuildType("debug", "FREE_ORDER"))
        assertEquals("CONTINUOUS", QuickScanReaderPolicy.forBuildType("release", "FREE_ORDER"))
        assertEquals("CONTINUOUS", QuickScanReaderPolicy.forBuildType("benchmark", "FREE_ORDER"))
    }

    @Test
    fun `an unknown reader is rejected`() {
        assertThrows<IllegalArgumentException> { QuickScanReaderPolicy.forBuildType("debug", "free") }
        assertThrows<IllegalArgumentException> { QuickScanReaderPolicy.forBuildType("release", "") }
    }
}
