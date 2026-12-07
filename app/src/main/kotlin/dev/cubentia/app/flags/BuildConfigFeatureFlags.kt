package dev.cubentia.app.flags

import dev.cubentia.app.BuildConfig
import dev.cubentia.application.port.FeatureFlag
import dev.cubentia.application.port.FeatureFlags
import dev.cubentia.application.port.FlagLevel
import javax.inject.Inject

/**
 * The only reader of `BuildConfig` in `:app` (AD-18): parses the `FLAG=LEVEL,...` string that
 * build-logic sets per build type. A missing, duplicate or unknown entry is a programmer error and
 * throws [IllegalStateException] at construction.
 */
class BuildConfigFeatureFlags(
    encodedLevels: String,
) : FeatureFlags {
    @Inject
    constructor() : this(BuildConfig.FEATURE_FLAG_LEVELS)

    private val levels: Map<FeatureFlag, FlagLevel> = parse(encodedLevels)

    override fun level(flag: FeatureFlag): FlagLevel = levels.getValue(flag)

    internal companion object {
        fun parse(encoded: String): Map<FeatureFlag, FlagLevel> {
            val entries =
                encoded
                    .split(",")
                    .filter { it.isNotBlank() }
                    .map { entry ->
                        val parts = entry.split("=")
                        check(parts.size == 2) { "Malformed feature-flag entry '$entry' in '$encoded'" }
                        val flag =
                            FeatureFlag.entries.firstOrNull { it.name == parts[0].trim() }
                                ?: error("Unknown feature flag '${parts[0]}' in '$encoded'")
                        val level =
                            FlagLevel.entries.firstOrNull { it.name == parts[1].trim() }
                                ?: error("Unknown level '${parts[1]}' for $flag in '$encoded'")
                        flag to level
                    }
            val duplicates = entries.groupBy({ it.first }).filterValues { it.size > 1 }.keys
            check(duplicates.isEmpty()) { "Duplicate feature flags $duplicates in '$encoded'" }
            val levels = entries.toMap()
            val missing = FeatureFlag.entries - levels.keys
            check(missing.isEmpty()) { "Feature flags $missing have no level in '$encoded'" }
            return levels
        }
    }
}

/**
 * Story 10.40 (SCP 2026-12-06 quick-scan-free-order-back-end): the Quick Scan reader build-logic chose for this build
 * type (`QuickScanReaderPolicy`): the free-order reader in the debug build, the continuous mapper in every other. Read
 * here because this file is the only reader of `BuildConfig` in `:app` (AD-18). It is not a feature flag and changes no
 * level; Story 10.42 removes it with the switch.
 */
internal object QuickScanReaderSwitch {
    const val FREE_ORDER = "FREE_ORDER"

    val reader: String get() = BuildConfig.QUICK_SCAN_READER

    val freeOrder: Boolean get() = reader == FREE_ORDER
}
