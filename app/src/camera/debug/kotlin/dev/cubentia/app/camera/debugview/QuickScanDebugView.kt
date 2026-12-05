package dev.cubentia.app.camera.debugview

/**
 * GH #409: the process-wide runtime toggle of the Quick Scan debug views (the peaks-and-lattice overlay and the GH #414
 * model-input thumbnail), off by default. Only the debug adb receiver sets it. GH #498: it lives in the debug camera
 * source set, so no other build compiles it.
 */
internal object QuickScanDebugView {
    @Volatile private var on = false

    /** Whether the debug views are drawn. */
    val enabled: Boolean get() = on

    fun set(value: Boolean) {
        on = value
    }

    /** Flips the toggle and returns its new value. */
    @Synchronized
    fun toggle(): Boolean {
        on = !on
        return on
    }
}
