package dev.cubentia.buildlogic.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class FeatureFlagLevelsTest {
    @Test
    fun `debug levels follow wired entry points`() {
        assertEquals(
            "QUICK_SCAN=BETA,PLACEMENT=GA,CASE_RECOGNITION=GA,TEST_ME=GA,CAMERA_SCAN=GA,ADAPTIVE_ASSISTANCE=GA",
            FeatureFlagLevels.forBuildType("debug"),
        )
    }

    @Test
    fun `release ships Guided Scan and CASE_RECOGNITION as GA, Quick Scan and Placement as BETA`() {
        assertEquals(
            "QUICK_SCAN=BETA,PLACEMENT=BETA,CASE_RECOGNITION=GA,TEST_ME=BETA,CAMERA_SCAN=GA,ADAPTIVE_ASSISTANCE=GA",
            FeatureFlagLevels.forBuildType("release"),
        )
        assertEquals(FeatureFlagLevels.byBuildType["release011"], FeatureFlagLevels.byBuildType["release"])
        val levels = FeatureFlagLevels.byBuildType.getValue("release")
        assertEquals(true, FeatureFlagLevels.isCameraEnabled(levels))
        assertEquals(true, FeatureFlagLevels.isContinuousModelEnabled(levels))
        assertEquals(emptyList<String>(), FeatureFlagLevels.cameraViolations("release", levels))
    }

    @Test
    fun `a release with every camera flag OFF enables no camera, model or LiteRT`() {
        assertEquals(false, FeatureFlagLevels.isCameraEnabled(cameraOffRelease))
        assertEquals(false, FeatureFlagLevels.isContinuousModelEnabled(cameraOffRelease))
        assertEquals(false, FeatureFlagLevels.isLiteRtEnabled(cameraOffRelease))
        assertEquals(emptyList<String>(), FeatureFlagLevels.cameraViolations("release", cameraOffRelease))
    }

    @Test
    fun `benchmark carries the release levels`() {
        assertEquals(FeatureFlagLevels.forBuildType("release"), FeatureFlagLevels.forBuildType("benchmark"))
        assertEquals(FeatureFlagLevels.byBuildType["release"], FeatureFlagLevels.byBuildType["benchmark"])
    }

    @Test
    fun `the opt-in cornerR8 test build type raises the camera and LiteRT flags over the release levels`() {
        assertEquals(
            "QUICK_SCAN=BETA,PLACEMENT=BETA,CASE_RECOGNITION=GA,TEST_ME=BETA,CAMERA_SCAN=BETA,ADAPTIVE_ASSISTANCE=GA",
            FeatureFlagLevels.forBuildType("cornerR8"),
        )
        val levels = FeatureFlagLevels.byBuildType.getValue("cornerR8")
        assertEquals(true, FeatureFlagLevels.isContinuousModelEnabled(levels))
        assertEquals(true, FeatureFlagLevels.isLiteRtEnabled(levels))
    }

    @Test
    fun `the opt-in release011 build type enables continuous Quick Scan`() {
        assertEquals(
            "QUICK_SCAN=BETA,PLACEMENT=BETA,CASE_RECOGNITION=GA,TEST_ME=BETA,CAMERA_SCAN=GA,ADAPTIVE_ASSISTANCE=GA",
            FeatureFlagLevels.forBuildType("release011"),
        )
        val levels = FeatureFlagLevels.byBuildType.getValue("release011")
        assertEquals(true, FeatureFlagLevels.isCameraEnabled(levels))
        assertEquals(true, FeatureFlagLevels.isContinuousModelEnabled(levels))
        assertEquals(true, FeatureFlagLevels.isLiteRtEnabled(levels))
    }

    @Test
    fun `only continuous Quick Scan needs LiteRT`() {
        val base = cameraOffRelease + ("CAMERA_SCAN" to "GA")
        assertEquals(false, FeatureFlagLevels.isContinuousModelEnabled(base))
        assertEquals(false, FeatureFlagLevels.isLiteRtEnabled(base))

        val continuousOnly = base + ("QUICK_SCAN" to "BETA")
        assertEquals(true, FeatureFlagLevels.isContinuousModelEnabled(continuousOnly))
        assertEquals(true, FeatureFlagLevels.isLiteRtEnabled(continuousOnly))

        // GH #559: Case recognition reads the Guided Scan, so its level never pulls in a model.
        val caseOnly = base + ("CASE_RECOGNITION" to "GA")
        assertEquals(false, FeatureFlagLevels.isContinuousModelEnabled(caseOnly))
        assertEquals(false, FeatureFlagLevels.isLiteRtEnabled(caseOnly))
    }

    @Test
    fun `unknown build type is rejected`() {
        assertThrows<IllegalArgumentException> { FeatureFlagLevels.forBuildType("staging") }
    }

    @Test
    fun `missing flag, unknown flag or unknown level is rejected`() {
        val all = FeatureFlagLevels.flags.associateWith { "GA" }
        assertThrows<IllegalArgumentException> { FeatureFlagLevels.encode(all - "TEST_ME") }
        assertThrows<IllegalArgumentException> { FeatureFlagLevels.encode(all + ("NEW_FLAG" to "GA")) }
        assertThrows<IllegalArgumentException> { FeatureFlagLevels.encode(all + ("TEST_ME" to "ON")) }
    }

    companion object {
        /** The release levels with every camera flag OFF: the all-OFF fixture that keeps pre-0.11.0 coverage. */
        val cameraOffRelease: Map<String, String> =
            FeatureFlagLevels.byBuildType.getValue("release") + FeatureFlagLevels.cameraFlags.associateWith { "OFF" }
    }
}
