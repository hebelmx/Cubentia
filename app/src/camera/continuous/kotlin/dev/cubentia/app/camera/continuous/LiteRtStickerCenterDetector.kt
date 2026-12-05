package dev.cubentia.app.camera.continuous

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Looper
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.cubentia.app.ScanDiagnostics
import dev.cubentia.app.camera.StickerCenterDetection
import dev.cubentia.app.camera.StickerCenterDetector
import dev.cubentia.app.camera.YuvFrame
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import javax.inject.Inject
import javax.inject.Singleton

/** One loaded model; the seam that lets JVM tests drive inference-time failures without `libLiteRt.so`. */
internal interface StickerCenterInferenceSession {
    fun run(
        input: ByteBuffer,
        output: ByteBuffer,
    )

    fun close()
}

/** How [LiteRtStickerCenterDetector.detect] fills the model input; the seam that lets JVM tests drive a null fill (GH #496). */
internal typealias StickerCenterYuvInputFill = (
    YuvFrame,
    Int,
    ByteArray,
    StickerCenterModelTransform.YuvInputScratch,
) -> StickerCenterModelTransform.LetterboxParams?

/**
 * LiteRT v2 INT8 sticker-center heatmap detector (`com.google.ai.edge.litert`, AD-9 / Story 10.31).
 *
 * Runs exclusively off the main thread on XNNPACK CPU with 2 threads using pre-allocated direct buffers.
 * A frame that fails input conversion or peak decoding is counted once and returns [StickerCenterDetection.SKIPPED]
 * (GH #403), not an empty view; a frame the pipeline could not sample is counted too ([countFailedFrame], GH #397): one
 * count for both. Its session stays open for the next frame, until [FAILED_FRAMES_LIMIT] frames in a row have failed.
 * Model initialization and inference failures latch [unavailable] for the lifetime of this singleton. That run of
 * failed frames (GH #390, PO decision 2026-12-03), and [close] (GH #404), which the last [release] calls, make it
 * unavailable only until the next [retain]: a disabled detector must never look like an empty view.
 * Never persists, writes to disk, or transmits any camera frame (AD-13).
 */
@Singleton
internal class LiteRtStickerCenterDetector
    internal constructor(
        private val loadModel: () -> ByteBuffer,
        private val openSession: (ByteBuffer) -> StickerCenterInferenceSession?,
        private val fillYuvInput: StickerCenterYuvInputFill = StickerCenterModelTransform::fillYuvInput,
    ) : StickerCenterDetector {
        internal constructor(loadModel: () -> ByteBuffer) : this(loadModel, { openLiteRtSession(it) })

        @Inject
        constructor(
            @ApplicationContext context: Context,
        ) : this({ loadModelBuffer(context) }) {
            debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        }

        /** Set only by the injected constructor: a debuggable app checks the calling thread in [detect]. */
        private var debuggable = false

        /** A failure latch: nothing retries for the rest of the process. */
        @Volatile private var failed = false

        @Volatile private var closed = false

        /** [FAILED_FRAMES_LIMIT] frames in a row failed in this scan; the next [retain] tries again (GH #390). */
        @Volatile private var failedRun = false

        override val unavailable: Boolean get() = failed || failedRun || closed

        private val lock = Any()
        private var session: StickerCenterInferenceSession? = null
        private var initAttempted = false
        private var users = 0
        private var failedFramesInARow = 0
        private var failedFrameCount = 0
        internal val failedFrames: Int get() = synchronized(lock) { failedFrameCount }

        private val inputBytes = ByteArray(StickerCenterModelContract.INPUT_BYTES)

        /** Whether [inputBytes] holds the model input of the last [detect] (Story 10.34 [copyModelInput]). */
        private var inputValid = false
        private val yuvScratch = StickerCenterModelTransform.YuvInputScratch()
        private val inputBuffer: ByteBuffer =
            ByteBuffer.allocateDirect(StickerCenterModelContract.INPUT_BYTES).order(ByteOrder.nativeOrder())
        private val outputBuffer: ByteBuffer =
            ByteBuffer
                .allocateDirect(StickerCenterModelContract.OUTPUT_FLOATS * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
        private val outputFloatView = outputBuffer.asFloatBuffer()
        private val outputFloats = FloatArray(StickerCenterModelContract.OUTPUT_FLOATS)

        /** Whether the caller is on the main looper's thread; false where there is no Android looper (plain JVM tests). */
        private fun onMainThread(): Boolean = runCatching { Looper.getMainLooper()?.thread === Thread.currentThread() }.getOrDefault(false)

        override fun detect(
            frame: YuvFrame,
            rotationDegrees: Int,
            viewWidth: Int,
            viewHeight: Int,
        ): StickerCenterDetection {
            // Debug builds only: inference belongs to the analyzer thread, never the main thread (Story 10.31 follow-up).
            check(!debuggable || !onMainThread()) { "StickerCenterDetector.detect must not run on the main thread" }
            if (frame.left < 0 || frame.top < 0 || frame.width <= 0 || frame.height <= 0) return StickerCenterDetection.EMPTY
            synchronized(lock) {
                inputValid = false
                val active = ensureSession() ?: return StickerCenterDetection.EMPTY
                return try {
                    val params =
                        fillYuvInput(frame, rotationDegrees, inputBytes, yuvScratch)
                            ?: run {
                                // GH #403: a frame it cannot read is a skipped frame, counted once like a failed conversion.
                                recordFailedFrame()
                                return StickerCenterDetection.SKIPPED
                            }
                    val dtMs = runInference(active) ?: return StickerCenterDetection.EMPTY
                    inputValid = true
                    val peaks =
                        StickerCenterModelTransform.decodePeaks(
                            output = outputFloats,
                            params = params,
                            cropLeft = frame.left,
                            cropTop = frame.top,
                            cropRight = frame.right,
                            cropBottom = frame.bottom,
                            rotationDegrees = rotationDegrees,
                            viewWidth = viewWidth,
                            viewHeight = viewHeight,
                            threshold = StickerCenterModelContract.SUPPORT_THRESHOLD,
                            maxPeaks = StickerCenterModelContract.CONTINUOUS_MAX_PEAKS,
                            // GH #415: peaks land on the visible preview (the viewport crop), whatever region was read.
                            viewLeft = frame.viewLeft,
                            viewTop = frame.viewTop,
                            viewRight = frame.viewRight,
                            viewBottom = frame.viewBottom,
                        )
                    StickerCenterDetection(
                        peaks = peaks,
                        uprightWidth = params.uprightWidth,
                        uprightHeight = params.uprightHeight,
                        inferenceMs = dtMs,
                        inputScale = params.scale,
                        inputPadLeft = params.padLeft,
                        inputPadTop = params.padTop,
                    )
                } catch (_: Exception) {
                    inputValid = false
                    recordFailedFrame()
                    StickerCenterDetection.SKIPPED
                }
            }
        }

        /** GH #397, GH #438: a frame that failed outside [detect] joins the same failed-frame counts. */
        override fun countFailedFrame() {
            synchronized(lock) { recordFailedFrame() }
        }

        override fun countGoodFrame() {
            synchronized(lock) { failedFramesInARow = 0 }
        }

        override fun retain() {
            synchronized(lock) {
                users++
                // Every scan starts its own run of failed frames, also one opened before the last engine closed.
                failedFramesInARow = 0
                if (closed || failedRun) {
                    closed = false
                    failedRun = false
                    // The session loads again on the next frame; a failure latch is not undone.
                    initAttempted = false
                }
            }
        }

        override fun release() {
            synchronized(lock) {
                if (users == 0) return
                users--
                if (users == 0) close()
            }
        }

        /**
         * Caller holds [lock]. Counts one bad frame and reports the total; the report never throws (GH #389). The
         * [FAILED_FRAMES_LIMIT]th in a row with no good frame between closes the session and makes the detector
         * [unavailable] until the next [retain] (GH #390).
         */
        private fun recordFailedFrame() {
            failedFrameCount++
            runCatching { ScanDiagnostics.onQuickScanFrameFailed(failedFrameCount) }
            if (!failed && !failedRun && ++failedFramesInARow >= FAILED_FRAMES_LIMIT) {
                logWarning(
                    "$FAILED_FRAMES_LIMIT frames failed in a row; detector unavailable until the next scan",
                    IllegalStateException("failed frames in a row"),
                )
                failedRun = true
                closeSession()
            }
        }

        /** Story 10.34: a copy of the last [detect]'s model input, for the debug Quick Scan session recording's frame tap only. */
        override fun copyModelInput(into: ByteArray): Boolean =
            synchronized(lock) {
                if (!inputValid || into.size < StickerCenterModelContract.INPUT_BYTES) return false
                System.arraycopy(inputBytes, 0, into, 0, StickerCenterModelContract.INPUT_BYTES)
                true
            }

        /**
         * Packed RGB still-parity helper kept inside `app/src/camera/continuous/` so instrumented tests
         * verify exact PC-to-Android peak parity without ever importing `org.tensorflow.lite.Interpreter`.
         */
        internal fun detectRgb(
            rgb: ByteArray,
            width: Int,
            height: Int,
            threshold: Float = StickerCenterModelContract.DEFAULT_THRESHOLD,
            maxPeaks: Int = StickerCenterModelContract.MAX_PEAKS,
        ): StickerCenterDetection {
            if (width <= 0 || height <= 0 || rgb.size / 3 / width < height) {
                return StickerCenterDetection.EMPTY
            }
            synchronized(lock) {
                inputValid = false
                val active = ensureSession() ?: return StickerCenterDetection.EMPTY
                val params =
                    StickerCenterModelTransform.fillRgbArrayInput(rgb, width, height, inputBytes) ?: return StickerCenterDetection.EMPTY
                val dtMs = runInference(active) ?: return StickerCenterDetection.EMPTY
                inputValid = true
                return decodeUpright(params, dtMs, threshold, maxPeaks)
            }
        }

        /**
         * GH #497: inference on an already letterboxed model input (a recorded session's stored frame), decoded with
         * [letterbox] as [detect] decodes a live frame: a peak outside the letterboxed image is dropped before it counts
         * toward [maxPeaks]. Peaks are in [letterbox]'s upright pixels.
         */
        internal fun detectModelInput(
            modelInput: ByteArray,
            letterbox: StickerCenterModelTransform.LetterboxParams,
            threshold: Float,
            maxPeaks: Int,
        ): StickerCenterDetection {
            if (modelInput.size != StickerCenterModelContract.INPUT_BYTES) return StickerCenterDetection.EMPTY
            synchronized(lock) {
                inputValid = false
                val active = ensureSession() ?: return StickerCenterDetection.EMPTY
                modelInput.copyInto(inputBytes)
                val dtMs = runInference(active) ?: return StickerCenterDetection.EMPTY
                inputValid = true
                return decodeUpright(letterbox, dtMs, threshold, maxPeaks)
            }
        }

        /** Caller holds [lock]. Decodes the last inference for an upright image that is its own crop and view. */
        private fun decodeUpright(
            params: StickerCenterModelTransform.LetterboxParams,
            inferenceMs: Double,
            threshold: Float,
            maxPeaks: Int,
        ): StickerCenterDetection =
            StickerCenterDetection(
                peaks =
                    StickerCenterModelTransform.decodePeaks(
                        output = outputFloats,
                        params = params,
                        cropLeft = 0,
                        cropTop = 0,
                        cropRight = params.uprightWidth,
                        cropBottom = params.uprightHeight,
                        rotationDegrees = 0,
                        viewWidth = params.uprightWidth,
                        viewHeight = params.uprightHeight,
                        threshold = threshold,
                        maxPeaks = maxPeaks,
                    ),
                uprightWidth = params.uprightWidth,
                uprightHeight = params.uprightHeight,
                inferenceMs = inferenceMs,
                inputScale = params.scale,
                inputPadLeft = params.padLeft,
                inputPadTop = params.padTop,
            )

        private fun runInference(active: StickerCenterInferenceSession): Double? =
            try {
                inputBuffer.clear()
                inputBuffer.put(inputBytes)
                inputBuffer.rewind()
                outputBuffer.clear()
                val t0 = System.nanoTime()
                active.run(inputBuffer, outputBuffer)
                val dtMs = (System.nanoTime() - t0) / 1_000_000.0
                outputFloatView.rewind()
                outputFloatView.get(outputFloats)
                dtMs
            } catch (e: Exception) {
                logWarning("LiteRT sticker-center inference failed; disabling detector", e)
                latchDisabled()
                null
            } catch (e: LinkageError) {
                logWarning("LiteRT runtime linkage error; disabling detector", e)
                latchDisabled()
                null
            }

        /** A failed inference never retries: the next frame would repeat the same failure and log it again (GH #390: [unavailable]). */
        private fun latchDisabled() {
            failed = true
            closeSession()
        }

        /** Caller holds [lock]. A session close that throws still leaves no session (GH #496). */
        private fun closeSession() {
            runCatching { session?.close() }
            session = null
        }

        private fun ensureSession(): StickerCenterInferenceSession? {
            if (unavailable) return null
            session?.let { return it }
            if (initAttempted) return null
            initAttempted = true
            session =
                try {
                    openSession(loadModel())
                } catch (e: Exception) {
                    logWarning("Unable to load ${StickerCenterModelContract.MODEL_ASSET}; continuous detector disabled", e)
                    null
                } catch (e: LinkageError) {
                    logWarning("LiteRT runtime unavailable; continuous detector disabled", e)
                    null
                }
            // GH #390: the one load attempt failed, or the model did not match the tensor contract.
            if (session == null) failed = true
            return session
        }

        /**
         * Closes the session and makes the detector [unavailable] until the next [retain] (GH #404), so a closed detector
         * never reads as an empty view. [copyModelInput] no longer hands out the last model input, and a session close that
         * throws still leaves the detector fully closed (GH #496).
         */
        internal fun close() {
            synchronized(lock) {
                closed = true
                inputValid = false
                closeSession()
            }
        }

        internal companion object {
            private const val TAG = "LiteRtStickerCenterDet"

            /** GH #390 (PO decision 2026-12-03): this many failed frames in a row make the detector unavailable to that scan. */
            const val FAILED_FRAMES_LIMIT = 30

            private fun logWarning(
                message: String,
                error: Throwable,
            ) {
                runCatching { Log.w(TAG, message, error) }
            }

            private fun openLiteRtSession(modelBuffer: ByteBuffer): StickerCenterInferenceSession? {
                val options =
                    Interpreter.Options().apply {
                        setNumThreads(StickerCenterModelContract.NUM_THREADS)
                        setUseXNNPACK(true)
                    }
                val interpreter = Interpreter(modelBuffer, options)
                if (!matchesModelContract(interpreter)) {
                    interpreter.close()
                    return null
                }
                return object : StickerCenterInferenceSession {
                    override fun run(
                        input: ByteBuffer,
                        output: ByteBuffer,
                    ) = interpreter.run(input, output)

                    override fun close() = interpreter.close()
                }
            }

            private fun matchesModelContract(tflite: Interpreter): Boolean {
                if (tflite.inputTensorCount < 1 || tflite.outputTensorCount < 1) {
                    logWarning(
                        "Model tensor count invalid",
                        IllegalStateException("in=${tflite.inputTensorCount} out=${tflite.outputTensorCount}"),
                    )
                    return false
                }
                val inTensor = tflite.getInputTensor(0)
                val outTensor = tflite.getOutputTensor(0)
                val expectedInShape =
                    intArrayOf(
                        1,
                        StickerCenterModelContract.INPUT_SIZE,
                        StickerCenterModelContract.INPUT_SIZE,
                        StickerCenterModelContract.CHANNELS,
                    )
                val expectedOutShape =
                    intArrayOf(
                        1,
                        StickerCenterModelContract.HEATMAP_SIZE,
                        StickerCenterModelContract.HEATMAP_SIZE,
                        StickerCenterModelContract.OUTPUT_CHANNELS,
                    )
                val ok =
                    inTensor.dataType() == DataType.UINT8 &&
                        inTensor.shape().contentEquals(expectedInShape) &&
                        outTensor.dataType() == DataType.FLOAT32 &&
                        outTensor.shape().contentEquals(expectedOutShape)
                if (!ok) {
                    logWarning(
                        "Model tensor contract mismatch",
                        IllegalArgumentException(
                            "in=${inTensor.dataType()}${inTensor.shape().contentToString()} " +
                                "out=${outTensor.dataType()}${outTensor.shape().contentToString()}",
                        ),
                    )
                }
                return ok
            }

            private fun loadModelBuffer(context: Context): ByteBuffer =
                try {
                    context.assets.openFd(StickerCenterModelContract.MODEL_ASSET).use { fd ->
                        FileInputStream(fd.fileDescriptor).use { input ->
                            input.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
                        }
                    }
                } catch (_: Exception) {
                    val bytes = context.assets.open(StickerCenterModelContract.MODEL_ASSET).use { it.readBytes() }
                    ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
                        put(bytes)
                        rewind()
                    }
                }
        }
    }
