package dev.cubentia.app.flags

import dev.cubentia.app.BuildConfig
import dev.cubentia.application.port.FeatureFlag
import dev.cubentia.application.port.FlagLevel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class BuildConfigFeatureFlagsTest {
    /**
     * The release branch runs only with `-Pcubentia.releaseUnitTests=true` (GH #500). The release string is also checked
     * by build-logic's CameraCompositionFunctionalTest (generateReleaseBuildConfig) and FeatureFlagLevelsTest.
     */
    @Test
    fun `levels come from build-logic per build type`() {
        val expected: Map<FeatureFlag, FlagLevel> =
            when (BuildConfig.BUILD_TYPE) {
                "debug" -> {
                    FeatureFlag.entries.associateWith { if (it == FeatureFlag.QUICK_SCAN) FlagLevel.BETA else FlagLevel.GA }
                }

                // Story 10.11 runs 1 and 2: Guided Scan and Case recognition GA, Quick Scan and Placement BETA.
                "release" -> {
                    mapOf(
                        FeatureFlag.QUICK_SCAN to FlagLevel.BETA,
                        FeatureFlag.PLACEMENT to FlagLevel.BETA,
                        FeatureFlag.CASE_RECOGNITION to FlagLevel.GA,
                        FeatureFlag.TEST_ME to FlagLevel.BETA,
                        FeatureFlag.CAMERA_SCAN to FlagLevel.GA,
                        FeatureFlag.ADAPTIVE_ASSISTANCE to FlagLevel.GA,
                    )
                }

                else -> {
                    error("No expectation for build type ${BuildConfig.BUILD_TYPE}")
                }
            }
        val flags = BuildConfigFeatureFlags()
        FeatureFlag.entries.forEach { assertEquals(expected.getValue(it), flags.level(it), it.name) }
    }

    /**
     * Story 10.40: the debug build reads Quick Scan with the free-order reader unless `-PquickScanReader` chose otherwise
     * (the build passes that choice to this JVM); every other build type keeps the mapper.
     */
    @Test
    fun `the Quick Scan reader comes from build-logic per build type`() {
        val expected =
            if (BuildConfig.BUILD_TYPE == "debug") System.getProperty("cubentia.quickScanReader") ?: "FREE_ORDER" else "CONTINUOUS"
        assertEquals(expected, QuickScanReaderSwitch.reader)
        assertEquals(expected == "FREE_ORDER", QuickScanReaderSwitch.freeOrder)
    }

    @Test
    fun `parses an explicit levels string`() {
        val encoded = FeatureFlag.entries.joinToString(",") { "$it=${if (it == FeatureFlag.TEST_ME) "BETA" else "OFF"}" }
        val flags = BuildConfigFeatureFlags(encoded)
        assertEquals(FlagLevel.BETA, flags.level(FeatureFlag.TEST_ME))
        assertEquals(FlagLevel.OFF, flags.level(FeatureFlag.QUICK_SCAN))
    }

    @Test
    fun `missing flag throws`() {
        val encoded = FeatureFlag.entries.drop(1).joinToString(",") { "$it=GA" }
        assertThrows<IllegalStateException> { BuildConfigFeatureFlags(encoded) }
    }

    @Test
    fun `unknown level throws`() {
        val encoded = FeatureFlag.entries.joinToString(",") { "$it=ON" }
        assertThrows<IllegalStateException> { BuildConfigFeatureFlags(encoded) }
    }

    @Test
    fun `unknown flag, duplicate or malformed entry throws`() {
        val valid = FeatureFlag.entries.joinToString(",") { "$it=GA" }
        assertThrows<IllegalStateException> { BuildConfigFeatureFlags("$valid,NEW_FLAG=GA") }
        assertThrows<IllegalStateException> { BuildConfigFeatureFlags("$valid,TEST_ME=OFF") }
        assertThrows<IllegalStateException> { BuildConfigFeatureFlags("$valid,TEST_ME") }
        assertThrows<IllegalStateException> { BuildConfigFeatureFlags("") }
    }
}
