package dev.cubentia.buildlogic.policy

/**
 * GH #498 (AD-15): the Quick Scan debug views (peaks-and-lattice overlay, model-input thumbnail, their toggle and probe)
 * are debug-only developer tools. Every non-debuggable variant must carry no class of their package
 * `dev/cubentia/app/camera/debugview/`, and no class of theirs by name in any other package, so moving one back into
 * shared code fails too. Run by `check<Variant>FixtureWriter`, beside [FixtureWriterPolicy].
 */
object DebugViewPolicy {
    const val CLASS_PACKAGE = "dev/cubentia/app/camera/debugview/"

    /** Simple names of the debug view classes; a nested, companion or file-facade (`…Kt`) class counts too. */
    val classNames: List<String> =
        listOf(
            "ContinuousDebugOverlay",
            "DebugLattice",
            "DebugPeak",
            "ModelInputThumbnail",
            "QuickScanDebugProbe",
            "QuickScanDebugView",
            "QuickScanDebugViewModule",
            "QuickScanDebugViewReceiver",
        )

    fun isDebugViewClass(path: String): Boolean {
        val normalized = path.replace('\\', '/')
        if (normalized.startsWith(CLASS_PACKAGE) || "/$CLASS_PACKAGE" in normalized) return true
        if ("dev/cubentia/" !in normalized) return false
        return normalized
            .substringAfterLast('/')
            .removeSuffix(".class")
            .split('$', '_')
            .any { it.removeSuffix("Kt") in classNames }
    }

    /** One violation per offending compiled class ([classes], paths relative to a class root or jar). */
    fun violations(classes: Collection<String>): List<String> =
        classes.filter(::isDebugViewClass).sorted().map { "Non-debuggable variant contains debug-view class $it" }
}
