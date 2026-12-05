package dev.cubentia.buildlogic.policy

/**
 * AD-18: feature-flag levels per build type. This map is the only place levels are set; the
 * release plugin encodes it into the `FEATURE_FLAG_LEVELS` BuildConfig field read by `:app`.
 *
 * Flag and level names mirror `dev.cubentia.application.port.FeatureFlag` / `FlagLevel`;
 * the `:app` adapter rejects any mismatch at construction.
 */
object FeatureFlagLevels {
    val flags: List<String> =
        listOf("QUICK_SCAN", "PLACEMENT", "CASE_RECOGNITION", "TEST_ME", "CAMERA_SCAN", "ADAPTIVE_ASSISTANCE")

    val cameraFlags = setOf("CAMERA_SCAN", "QUICK_SCAN", "PLACEMENT", "CASE_RECOGNITION")
    val cameraDependentFlags = cameraFlags - "CAMERA_SCAN"
    val continuousModelFlags = setOf("QUICK_SCAN")
    val cornerModelFlags = setOf("CASE_RECOGNITION")
    val liteRtFlags = continuousModelFlags + cornerModelFlags

    /**
     * The only build types the retired two-corner code and its model are composed into (Story 11.4, AD-18). Case
     * recognition reads the Guided 6-face Scan, so no build that ships carries them whatever its flag level.
     */
    val cornerModelBuildTypes = setOf("debug", "cornerR8")

    fun isCameraEnabled(levels: Map<String, String>): Boolean = cameraFlags.any { levels[it] in setOf("BETA", "GA") }

    /** True when continuous Quick Scan (`QUICK_SCAN`, LiteRT v2 INT8 sticker-center detector) is above OFF. */
    fun isContinuousModelEnabled(levels: Map<String, String>): Boolean = continuousModelFlags.any { levels[it] in setOf("BETA", "GA") }

    /**
     * True when legacy corner detection (LiteRT 7-keypoint corner detector) is composed: [buildType] is in
     * [cornerModelBuildTypes] and `CASE_RECOGNITION` is above OFF in its [levels].
     */
    fun isCornerModelEnabled(
        buildType: String,
        levels: Map<String, String>,
    ): Boolean = buildType in cornerModelBuildTypes && cornerModelFlags.any { levels[it] in setOf("BETA", "GA") }

    /** True when [buildType] composes any LiteRT-backed camera detector (continuous or legacy corner). */
    fun isLiteRtEnabled(
        buildType: String,
        levels: Map<String, String>,
    ): Boolean = isContinuousModelEnabled(levels) || isCornerModelEnabled(buildType, levels)

    fun cameraViolations(
        buildType: String,
        levels: Map<String, String>,
    ): List<String> =
        cameraDependentFlags
            .filter { levels[it] in setOf("BETA", "GA") && levels["CAMERA_SCAN"] !in setOf("BETA", "GA") }
            .map { "$buildType: $it requires CAMERA_SCAN above OFF" }

    val levels: Set<String> = setOf("OFF", "BETA", "GA")

    /**
     * Story 7.8 pilot: the shipped teaching features ship in release. Story 10.11 run 1 (0.11.0, PO decision
     * 2026-11-30): the Guided Scan (`CAMERA_SCAN`) ships at GA. Story 10.11 run 2 (Story 11.4, PO decision 2026-12-04,
     * "build it, but no beta label"): `CASE_RECOGNITION` ships at GA, reading the Guided Scan with no corner model.
     */
    private val releaseGa: Set<String> = setOf("ADAPTIVE_ASSISTANCE", "CAMERA_SCAN", "CASE_RECOGNITION")

    /**
     * Issue #137 (PO decision): *Test me* ships in release as BETA, shown with its beta note. Story 10.11 run 1
     * (0.11.0, PO decision 2026-11-30): continuous Quick Scan and Placement ship as BETA.
     */
    private val releaseBeta: Set<String> = setOf("TEST_ME", "QUICK_SCAN", "PLACEMENT")

    private val releaseLevels: Map<String, String> =
        flags.associateWith {
            when (it) {
                in releaseGa -> "GA"
                in releaseBeta -> "BETA"
                else -> "OFF"
            }
        }

    /**
     * debug levels follow wiring (AD-18); release raises each flag in its own feature story (camera flags
     * through Story 10.11). benchmark measures what ships, so it always carries the release levels.
     */
    val byBuildType: Map<String, Map<String, String>> =
        mapOf(
            "debug" to
                flags.associateWith {
                    when (it) {
                        "QUICK_SCAN" -> "BETA"
                        "CASE_RECOGNITION" -> "GA"
                        else -> "GA"
                    }
                },
            "release" to releaseLevels,
            "benchmark" to releaseLevels,
            // Opt-in R8 test build type (-Pcubentia.cornerR8=true, Story 10.18 / 10.31); composes both LiteRT models, never shipped.
            // It runs CAMERA_SCAN at BETA, below release's GA since 0.11.0.
            "cornerR8" to releaseLevels + liteRtFlags.plus("CAMERA_SCAN").associateWith { "BETA" },
            // Opt-in 0.11.0-profile minified size/gate verification build type (-Pcubentia.release011=true, Story 10.31); never
            // shipped. Since 0.11.0 (Story 10.11 run 1) its levels equal release.
            "release011" to releaseLevels + mapOf("CAMERA_SCAN" to "GA", "PLACEMENT" to "BETA", "QUICK_SCAN" to "BETA"),
        )

    /** Encodes [levelsByFlag] as `FLAG=LEVEL,...` in [flags] order, rejecting a missing or unknown entry. */
    fun encode(levelsByFlag: Map<String, String>): String {
        val unknownFlags = levelsByFlag.keys - flags.toSet()
        require(unknownFlags.isEmpty()) { "Unknown feature flags: $unknownFlags" }
        return flags.joinToString(",") { flag ->
            val level = requireNotNull(levelsByFlag[flag]) { "Feature flag $flag has no level" }
            require(level in levels) { "Feature flag $flag has unknown level $level" }
            "$flag=$level"
        }
    }

    fun forBuildType(buildType: String): String {
        val levelsByFlag =
            requireNotNull(byBuildType[buildType]) {
                "Build type '$buildType' has no feature-flag levels; add it to FeatureFlagLevels.byBuildType."
            }
        return encode(levelsByFlag)
    }
}
