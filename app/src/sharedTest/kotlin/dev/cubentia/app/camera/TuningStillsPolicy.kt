package dev.cubentia.app.camera

/**
 * What the PC-to-Android peak parity test does with the tuning stills it finds pushed on the device (GitHub #506).
 *
 * The stills are pushed by hand (`docs/evidence/10-31/litert-v2-int8-benchmark.md` section 4), so a physical device
 * without them must fail instead of skipping silently. An emulator, or a run started with the instrumentation argument
 * [ALLOW_MISSING_ARGUMENT]`=true`, may skip. A partial push fails everywhere.
 */
enum class TuningStillsPolicy {
    RUN,
    SKIP,
    FAIL,
    ;

    companion object {
        const val ALLOW_MISSING_ARGUMENT: String = "cubentia.allowMissingTuningStills"

        fun decide(
            missing: Int,
            total: Int,
            isEmulator: Boolean,
            allowMissing: Boolean,
        ): TuningStillsPolicy =
            when {
                missing == 0 -> RUN
                missing < total -> FAIL
                isEmulator || allowMissing -> SKIP
                else -> FAIL
            }
    }
}
