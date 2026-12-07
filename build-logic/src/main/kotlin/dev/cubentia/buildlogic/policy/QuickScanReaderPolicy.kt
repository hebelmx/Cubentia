package dev.cubentia.buildlogic.policy

/**
 * Story 10.40 (SCP 2026-12-06 quick-scan-free-order-back-end): which reader Quick Scan runs per build type. This is the
 * one switch; the release plugin writes it into the `QUICK_SCAN_READER` BuildConfig field read by `:app`. The debug
 * build runs the free-order reader (`FreeFaceScan`), every other build type the continuous mapper until Story 10.42
 * removes the switch.
 */
object QuickScanReaderPolicy {
    const val FIELD = "QUICK_SCAN_READER"

    /** The Gradle property (`-PquickScanReader=CONTINUOUS`) that chooses the debug build's reader, for evidence runs. */
    const val PROPERTY = "quickScanReader"
    const val FREE_ORDER = "FREE_ORDER"
    const val CONTINUOUS = "CONTINUOUS"
    val readers: Set<String> = setOf(FREE_ORDER, CONTINUOUS)

    /**
     * The reader of [buildType]: [FREE_ORDER] for `debug`, [CONTINUOUS] for every other. [override] (the [PROPERTY]
     * value, null when not given) replaces it for `debug` only; an unknown value is rejected for every build type.
     */
    fun forBuildType(
        buildType: String,
        override: String? = null,
    ): String {
        require(override == null || override in readers) { "Unknown $PROPERTY '$override'; use one of $readers" }
        return if (buildType == "debug") override ?: FREE_ORDER else CONTINUOUS
    }
}
