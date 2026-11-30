package dev.cubentia.app.flags

import dev.cubentia.app.BuildConfig
import dev.cubentia.application.port.FeatureFlag
import dev.cubentia.application.port.FlagLevel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class BuildConfigFeatureFlagsTest {
    /**
     * Only the debug branch runs: `:app` has no release unit-test task. The release string is checked by
     * build-logic's CameraCompositionFunctionalTest (generateReleaseBuildConfig) and FeatureFlagLevelsTest.
     */
    @Test
    fun `levels come from build-logic per build type`() {
        val expected: Map<FeatureFlag, FlagLevel> =
            when (BuildConfig.BUILD_TYPE) {
                "debug" -> {
                    FeatureFlag.entries.associateWith { if (it == FeatureFlag.QUICK_SCAN) FlagLevel.BETA else FlagLevel.GA }
                }

                // Story 10.11 run 1 (0.11.0): Guided Scan GA, Quick Scan and Placement BETA, CASE_RECOGNITION OFF.
                "release" -> {
                    mapOf(
                        FeatureFlag.QUICK_SCAN to FlagLevel.BETA,
                        FeatureFlag.PLACEMENT to FlagLevel.BETA,
                        FeatureFlag.CASE_RECOGNITION to FlagLevel.OFF,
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
