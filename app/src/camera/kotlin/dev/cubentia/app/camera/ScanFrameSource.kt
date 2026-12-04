package dev.cubentia.app.camera

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.Camera
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.CameraXConfig
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.MeteringPointFactory
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.TorchState
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ExperimentalCameraProviderConfiguration
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.lifecycleScope
import com.google.common.util.concurrent.ListenableFuture
import dev.cubentia.app.ScanDiagnostics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Optional
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import javax.inject.Inject

private val EMPTY_STATS =
    dev.cubentia.domain.recognition
        .FrameStats(emptyList(), 0.0, 0.0, 0.0, 0)

internal data class ScanFrame(
    val stats: dev.cubentia.domain.recognition.FrameStats,
    val rotationDegrees: Int,
    val corner: CornerFrame? = null,
    val continuous: ContinuousFrame? = null,
    /** GH #390: no frame came out of the continuous analyzer and its detector is unavailable; nothing else is set. */
    val detectorFailed: Boolean = false,
    /**
     * GH #499: of a continuous frame, whether the preview it was mapped to is still the one on screen: false once the
     * preview was resized or replaced, or the camera stopped, after the frame's analysis began. Main thread only.
     */
    val viewCurrent: () -> Boolean = { true },
    val ring: () -> dev.cubentia.domain.recognition.CellReading? = { null },
)

internal interface ScanFrameSource {
    fun preview(context: Context): android.view.View

    fun start(
        owner: ComponentActivity,
        executor: ExecutorService,
        onFrame: (ScanFrame) -> Unit,
        onUnavailable: () -> Unit,
    )

    fun continuousMode(
        engine: ContinuousScanEngine?,
        analyzing: () -> Boolean,
    ) = Unit

    fun cornerMode(enabled: Boolean) = Unit

    /**
     * Story 10.37 E9: where the continuous Quick Scan reads the Learner's persisted calibration, on the analyzer thread for
     * every frame (so a late load or a mid-screen save reaches the next frame, whatever engine runs).
     */
    fun savedCalibration(calibration: () -> dev.cubentia.domain.recognition.CalibrationCenters?) = Unit

    /** Story 10.21: the calibration phase is shown; the torch may be lit in it as in the continuous Quick Scan. */
    fun calibrationMode(enabled: Boolean) = Unit

    fun stop()

    fun meter()

    /** GH #477: releases the continuous Quick Scan's metering on the cube now, on the main thread (e.g. on Reset). */
    fun releaseMetering() = Unit

    fun snapshot(): androidx.compose.ui.graphics.ImageBitmap? = null

    /**
     * The torch state last applied physically (Story 10.19): set when the camera's `enableTorch` future completed, so a
     * torch change re-meters only on the new exposure; null before any was applied.
     */
    fun torchApplied(): Boolean? = null

    /** Whether the bound camera has a flash unit; null before a camera is bound. */
    fun hasFlashUnit(): Boolean? = null

    /** The torch the continuous Quick Scan or calibration wants (Stories 10.21, 10.32); applied only on a camera with a flash unit. */
    fun torch(on: Boolean) = Unit

    /** The app went to the background (true) or came back (false): the torch is off while suspended. */
    fun suspendTorch(suspended: Boolean) = Unit
}

/**
 * GH #477: the camera calls the cube metering makes, on the main thread; behind an interface so tests need no bound
 * camera.
 */
internal interface CubeMeteringCamera {
    /** Metering points on the [width]×[height] analysis frame; throws IllegalStateException when analysis is unbound. */
    fun pointFactory(
        width: Int,
        height: Int,
    ): MeteringPointFactory

    fun start(action: FocusMeteringAction): ListenableFuture<*>

    fun cancel(): ListenableFuture<*>

    /** GH #473: the camera's exposure compensation range and step; null when it has none. */
    fun exposureSupport(): ExposureSupport?

    /** GH #473: sets the exposure compensation [index]; the future fails when it is out of range or refused. */
    fun setExposureIndex(index: Int): ListenableFuture<*>
}

private class BoundCubeMeteringCamera(
    private val control: CameraControl,
    private val info: CameraInfo,
    private val analysis: ImageAnalysis,
) : CubeMeteringCamera {
    override fun exposureSupport(): ExposureSupport? {
        val state = info.exposureState
        if (!state.isExposureCompensationSupported) return null
        return ExposureSupport(
            state.exposureCompensationRange.lower,
            state.exposureCompensationRange.upper,
            state.exposureCompensationStep.toDouble(),
        )
    }

    override fun setExposureIndex(index: Int): ListenableFuture<*> = control.setExposureCompensationIndex(index)

    override fun pointFactory(
        width: Int,
        height: Int,
    ): MeteringPointFactory = SurfaceOrientedMeteringPointFactory(width.toFloat(), height.toFloat(), analysis)

    override fun start(action: FocusMeteringAction): ListenableFuture<*> = control.startFocusAndMetering(action)

    override fun cancel(): ListenableFuture<*> = control.cancelFocusAndMetering()
}

internal class CameraXFrameSource
    @Inject
    constructor(
        private val cornerDetector: Optional<CornerDetector>,
    ) : ScanFrameSource {
        @VisibleForTesting
        internal constructor() : this(Optional.empty())

        private lateinit var context: Context
        private lateinit var owner: ComponentActivity
        private lateinit var analyzerExecutor: ExecutorService
        private var deliver: (ScanFrame) -> Unit = {}
        private var unavailable: () -> Unit = {}
        private var active = false
        private var startJob: Job? = null

        private fun cameraPhase() = active

        private var cameraProvider: ProcessCameraProvider? = null
        private val cameraStateObserver =
            Observer<CameraState> { state ->
                if (cameraUnavailable(state) && cameraPhase()) unavailable()
            }
        private var camera: Camera? = null
        private var previewView: PreviewView? = null

        @Volatile private var continuous: ContinuousScanEngine? = null

        @Volatile private var analyzing: () -> Boolean = { false }

        @Volatile private var savedCalibration: () -> dev.cubentia.domain.recognition.CalibrationCenters? = { null }

        override fun savedCalibration(calibration: () -> dev.cubentia.domain.recognition.CalibrationCenters?) {
            savedCalibration = calibration
        }

        override fun continuousMode(
            engine: ContinuousScanEngine?,
            analyzing: () -> Boolean,
        ) {
            val left = continuous != null && continuous !== engine
            this.analyzing = analyzing
            continuous = engine
            // GH #477: after the write, so a frame that sees the new generation also sees the new mode.
            if (left) {
                releaseMetering()
                // GH #473: the offset is not in force outside the continuous scan.
                releaseExposure()
            }
        }

        // GH #477: the continuous Quick Scan's metering on the cube. The policy and the camera calls stay on the main thread;
        // the analyzer reads the volatile flags and posts each frame with the generation it started under.

        @VisibleForTesting
        internal var cubeMetering = CubeMetering(ScanDiagnostics.QUICK_SCAN_CUBE_METERING)

        @VisibleForTesting
        internal var meterCubeFocus = ScanDiagnostics.QUICK_SCAN_METER_FOCUS

        @VisibleForTesting
        internal var cubeClock: () -> Long = SystemClock::elapsedRealtime

        @VisibleForTesting
        internal var cubeCamera: () -> CubeMeteringCamera? = { boundCubeCamera() }

        /** Advanced on the main thread by every release and bind; a frame posted under an older one is dropped. */
        @Volatile private var cubeGeneration = 0L

        @Volatile private var cubeColorHeld = false

        @Volatile private var cubeCancelPending = false

        private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

        // GH #473: the debug-only exposure offset. State is main-thread only; the analyzer reads the volatile flag.
        @VisibleForTesting
        internal var exposureOffsetEnabled = ScanDiagnostics.QUICK_SCAN_EXPOSURE_OFFSET

        private var appliedExposure = 0
        private var exposureInFlight = false
        private var exposureAttemptMs = Long.MIN_VALUE
        private var exposureUnsupportedLogged = false
        private var exposureToken = 0L

        /** True while an index other than 0 is in force (or being set), so it is restored on frames outside continuous. */
        @Volatile private var exposureOwed = false

        /** Whether the analyzer should post an exposure step for this frame. */
        private fun exposureStepNeeded(): Boolean = exposureOffsetEnabled && (exposureOwed || ExposureOffset.ev != 0.0)

        private fun postExposure(generation: Long) {
            if (!exposureStepNeeded()) return
            mainHandler.post { if (generation == cubeGeneration) stepExposure() }
        }

        /** The new camera starts at index 0: what was applied is forgotten and late results are ignored. */
        private fun rebindExposure() {
            exposureToken++
            appliedExposure = 0
            exposureInFlight = false
            exposureAttemptMs = Long.MIN_VALUE
            exposureUnsupportedLogged = false
            exposureOwed = false
        }

        /** Leaving the continuous scan, the camera stopping or the background: index 0 is restored at once if needed. */
        private fun releaseExposure() {
            if (!(ScanDiagnostics.QUICK_SCAN_EXPOSURE_OFFSET && exposureOffsetEnabled)) return
            exposureAttemptMs = Long.MIN_VALUE
            stepExposure()
        }

        private fun stepExposure() {
            if (!(ScanDiagnostics.QUICK_SCAN_EXPOSURE_OFFSET && exposureOffsetEnabled)) return
            val offset = ExposureOffset.ev
            val inContinuous = continuous != null && !torchSuspended && active
            if (!inContinuous && appliedExposure == 0 && !exposureInFlight) {
                exposureOwed = false
                return
            }
            val camera = cubeCamera() ?: return
            val support =
                try {
                    camera.exposureSupport()
                } catch (ignored: IllegalStateException) {
                    return
                }
            if (support == null) {
                if (!exposureUnsupportedLogged) {
                    exposureUnsupportedLogged = true
                    ScanDiagnostics.onExposureUnsupported()
                }
                return
            }
            val wanted = if (inContinuous) ExposureOffset.indexFor(offset, support.step, support.lower, support.upper) else 0
            if (wanted == appliedExposure || exposureInFlight) return
            val now = cubeClock()
            if (exposureAttemptMs != Long.MIN_VALUE && now - exposureAttemptMs < EXPOSURE_RETRY_MS) return
            exposureAttemptMs = now
            val token = exposureToken
            val future =
                try {
                    camera.setExposureIndex(wanted)
                } catch (ignored: IllegalStateException) {
                    null
                } catch (ignored: IllegalArgumentException) {
                    null
                } ?: return
            exposureInFlight = true
            exposureOwed = true
            future.addListener(
                {
                    if (token == exposureToken) {
                        exposureInFlight = false
                        if (runCatching { future.get() }.isSuccess) {
                            appliedExposure = wanted
                            exposureOwed = wanted != 0
                            ScanDiagnostics.onExposure(offset, wanted, support.lower, support.upper, support.step)
                        } else {
                            exposureOwed = appliedExposure != 0
                        }
                    }
                },
                { mainHandler.post(it) },
            )
        }

        override fun releaseMetering() {
            cubeGeneration++
            stepCubeMetering(CubeFrame.Held, 0, 0)
        }

        /**
         * A new bind, none, or a grid metering that replaced the cube regions: what was metered is forgotten, nothing is
         * left to cancel and late results are ignored.
         */
        @VisibleForTesting
        internal fun rebindCubeMetering() {
            cubeGeneration++
            rebindExposure()
            cubeMetering.rebound()
            publishCubeMetering()
        }

        private fun postCubeFrame(
            generation: Long,
            frame: CubeFrame,
            width: Int,
            height: Int,
        ) {
            if (!cubeMetering.enabled) return
            mainHandler.post {
                // Nothing is metered while the app is in the background, or once analysis is held (e.g. a dialog opened).
                if (generation == cubeGeneration) {
                    stepCubeMetering(if (torchSuspended || !analyzing()) CubeFrame.Held else frame, width, height)
                }
            }
        }

        private fun stepCubeMetering(
            frame: CubeFrame,
            width: Int,
            height: Int,
        ) {
            when (val command = cubeMetering.onFrame(frame, cubeClock())) {
                is CubeCommand.Meter -> {
                    val point = cubeMeteringPoint(command.region, width, height)
                    val region = command.region
                    ScanDiagnostics.onCubeMetering(
                        command.id,
                        region.left,
                        region.top,
                        region.right,
                        region.bottom,
                        width,
                        height,
                        meterCubeFocus,
                    )
                    callCubeCamera(command) { it.start(cubeMeteringAction(it.pointFactory(width, height), point, meterCubeFocus)) }
                }

                is CubeCommand.Cancel -> {
                    val region = command.region
                    ScanDiagnostics.onCubeMeteringCancel(command.id, region.left, region.top, region.right, region.bottom)
                    callCubeCamera(command) { it.cancel() }
                }

                null -> {
                    Unit
                }
            }
            publishCubeMetering()
        }

        /** Makes [command]'s camera [call]; with no bound camera, or a refused call, the command failed at once. */
        private fun callCubeCamera(
            command: CubeCommand,
            call: (CubeMeteringCamera) -> ListenableFuture<*>,
        ) {
            val future =
                try {
                    cubeCamera()?.let(call)
                } catch (ignored: IllegalStateException) {
                    // The analysis use case is no longer bound.
                    null
                } catch (ignored: IllegalArgumentException) {
                    null
                }
            if (future == null) {
                cubeResult(command, false)
                return
            }
            future.addListener(
                { cubeResult(command, runCatching { future.get() }.isSuccess) },
                { mainHandler.post(it) },
            )
        }

        private fun cubeResult(
            command: CubeCommand,
            success: Boolean,
        ) {
            // A superseded result changes nothing.
            if (!cubeMetering.onResult(command.id, success, cubeClock())) return
            val region = command.region
            ScanDiagnostics.onCubeMeteringResult(
                command.id,
                command is CubeCommand.Cancel,
                success,
                region.left,
                region.top,
                region.right,
                region.bottom,
            )
            publishCubeMetering()
        }

        /** Colour is held only while there is a camera that could be metered. */
        private fun publishCubeMetering() {
            cubeColorHeld = cubeMetering.holdColor && cubeCamera() != null
            cubeCancelPending = cubeMetering.cancelPending
        }

        private fun boundCubeCamera(): CubeMeteringCamera? {
            val bound = camera ?: return null
            // Never another scan's camera: only while this source's own analysis is still bound (GH #276).
            val analysis = analysisUseCase?.takeIf { cameraProvider?.isBound(it) == true } ?: return null
            return BoundCubeMeteringCamera(bound.cameraControl, bound.cameraInfo, analysis)
        }

        private var cameraStarted = false

        /** The preview view's size in pixels, read on the analyzer thread to place the grid; 0 until laid out. */
        @Volatile private var viewSize = 0 to 0

        /**
         * GH #499: advanced on the main thread by a new preview, a change of the preview's size and [stop]; written after
         * [viewSize], so a frame that reads the new generation also reads the new size.
         */
        @Volatile private var viewGeneration = 0L

        /** GH #499: false from a new preview until it is first laid out; until then [viewSize] is the old preview's. */
        @Volatile private var previewLaidOut = false

        /** The last analysed grid, as an AF/AE/AWB point on the analysis frame; null before the first frame. */
        @Volatile private var meteringGrid: MeteringGrid? = null

        @get:VisibleForTesting
        internal val meteringSquare: GridSquare? get() = meteringGrid?.square

        @Volatile private var appliedTorch: Boolean? = null

        @Volatile private var torchWanted = false

        @Volatile private var torchSuspended = false

        @Volatile private var torchAppliedAt = 0L

        @Volatile private var flashReported: Boolean? = null

        private var analysisUseCase: ImageAnalysis? = null

        /** The Preview this source bound; released with its analysis on stop (GH #276). */
        private var previewUseCase: Preview? = null

        override fun preview(context: Context): android.view.View {
            this.context = context
            return PreviewView(context).also {
                it.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                it.outlineProvider = ViewOutlineProvider.BOUNDS
                it.clipToOutline = true
                it.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ -> previewLaidOut(view) }
                previewView = it
                previewLaidOut = false
                viewGeneration++
            }
        }

        /** The preview [view] was laid out: only the current one's size counts, and only a change of it ages frames. */
        private fun previewLaidOut(view: android.view.View) {
            if (view !== previewView) return
            val size = view.width to view.height
            if (size != viewSize) {
                viewSize = size
                viewGeneration++
            }
            previewLaidOut = true
        }

        override fun start(
            owner: ComponentActivity,
            executor: ExecutorService,
            onFrame: (ScanFrame) -> Unit,
            onUnavailable: () -> Unit,
        ) {
            this.owner = owner
            analyzerExecutor = executor
            deliver = onFrame
            unavailable = onUnavailable
            active = true
            startCamera()
        }

        override fun stop() {
            active = false
            viewGeneration++
            // GH #477: the cube metering is cancelled while the camera is still attached.
            releaseMetering()
            // GH #473: index 0 goes back while the camera is still attached.
            releaseExposure()
            val lastCamera = camera
            val provider = cameraProvider
            val ours = listOfNotNull(previewUseCase, analysisUseCase)
            // The torch is physically off whenever the camera is released (hand-over, leaving the capture view, finish);
            // turned off while still attached, and skipped when another scan already took the camera over (GH #276).
            if (provider != null && ours.any(provider::isBound)) {
                lastCamera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(false)
            }
            // Released with the camera.
            appliedTorch = false
            startJob?.cancel()
            analysisUseCase?.clearAnalyzer()
            lastCamera?.cameraInfo?.cameraState?.removeObserver(cameraStateObserver)
            // Only this source's own use cases: the provider is process-wide, and a closed scan's late stop must never
            // release the next scan's camera (GH #276).
            if (provider != null) releaseOwnUseCases(ours, provider::isBound) { provider.unbind(*it.toTypedArray()) }
            previewUseCase = null
            camera = null
            cameraStarted = false
            rebindCubeMetering()
        }

        override fun meter() = meterOnGrid()

        override fun snapshot() = previewView?.bitmap?.asImageBitmap()

        override fun hasFlashUnit(): Boolean? = camera?.cameraInfo?.hasFlashUnit()

        override fun torch(on: Boolean) {
            torchWanted = on
            applyTorch(force = true)
        }

        override fun suspendTorch(suspended: Boolean) {
            torchSuspended = suspended
            // GH #477: the background releases the cube metering too.
            if (suspended) {
                releaseMetering()
                releaseExposure()
            }
            applyTorch(force = true)
        }

        /** Sets the torch to what is wanted; on frames ([force] false) only when it drifted (e.g. after a camera reopen). */
        private fun applyTorch(force: Boolean) {
            val bound = camera ?: return
            val hasFlash = bound.cameraInfo.hasFlashUnit()
            val lit = torchLit(hasFlash, torchWanted, torchSuspended, corner, calibrating, continuous != null)
            if (flashReported != hasFlash || force) {
                flashReported = hasFlash
                ScanDiagnostics.onTorch(hasFlash, lit)
            }
            if (!hasFlash) {
                appliedTorch = false
                return
            }
            val now = SystemClock.elapsedRealtime()
            val current = bound.cameraInfo.torchState.value == TorchState.ON
            if (!force && (current == lit || now - torchAppliedAt < TORCH_RETRY_MS)) {
                if (current == lit) appliedTorch = lit
                return
            }
            torchAppliedAt = now
            // Applied only once the future succeeds: a failed or cancelled change leaves the torch unapplied.
            val future = bound.cameraControl.enableTorch(lit)
            future.addListener(
                { if (runCatching { future.get() }.isSuccess) appliedTorch = lit },
                ContextCompat.getMainExecutor(context),
            )
        }

        override fun torchApplied(): Boolean? = appliedTorch

        /** Test hook (Story 10.37 E9): the torch state as if the camera had reported it applied. */
        @VisibleForTesting
        internal fun applyTorchForTest(lit: Boolean?) {
            appliedTorch = lit
        }

        /** Obtains the provider off the main thread, then binds on main once the preview has a viewport. */
        private fun startCamera() {
            val view = previewView ?: return
            if (cameraStarted || !cameraPhase()) return
            cameraStarted = true
            startJob =
                owner.lifecycleScope.launch {
                    val provider =
                        try {
                            withContext(Dispatchers.Default) {
                                configureBackCameraOnly()
                                ProcessCameraProvider.getInstance(context.applicationContext).get()
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (ignored: Exception) {
                            if (cameraPhase()) unavailable()
                            return@launch
                        }
                    cameraProvider = provider
                    if (cameraPhase()) bindWhenLaidOut(provider, view)
                }
        }

        /** Limits CameraX to the back camera; a process that already configured CameraX keeps its configuration. */
        @OptIn(ExperimentalCameraProviderConfiguration::class)
        private fun configureBackCameraOnly() {
            try {
                ProcessCameraProvider.configureInstance(
                    CameraXConfig.Builder
                        .fromConfig(Camera2Config.defaultConfig())
                        .setAvailableCamerasLimiter(CameraSelector.DEFAULT_BACK_CAMERA)
                        // Story 10.22: CameraX's own debug logging filled the device log buffer during a scan session.
                        .setMinimumLoggingLevel(Log.ERROR)
                        .build(),
                )
            } catch (ignored: IllegalStateException) {
                // Already configured in this process.
            }
        }

        private fun bindWhenLaidOut(
            provider: ProcessCameraProvider,
            view: PreviewView,
        ) {
            val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }

            fun bind(): Boolean {
                if (!cameraPhase() || previewView !== view) return true
                val viewPort = view.viewPort ?: return false
                // Sized once the viewport is known: a pane longer than 4:3 crops more of the frame (GH #158). GH #415: the
                // continuous Quick Scan reads the whole frame, so its size is chosen for the mode set then, not the pane.
                val analysis = analysis(analysisTarget(view.width, view.height, continuous = continuous != null))
                val useCases =
                    UseCaseGroup
                        .Builder()
                        .setViewPort(viewPort)
                        .addUseCase(preview)
                        .addUseCase(analysis)
                        .build()
                try {
                    camera?.cameraInfo?.cameraState?.removeObserver(cameraStateObserver)
                    provider.unbindAll()
                    previewUseCase = preview
                    camera =
                        provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, useCases).also { bound ->
                            // Bound but a critical error (disabled, fatal, Do Not Disturb, …): the camera-unavailable
                            // card, never remembered. An in-use error is not shown; CameraX retries the open.
                            bound.cameraInfo.cameraState.observe(owner, cameraStateObserver)
                        }
                    rebindCubeMetering()
                } catch (ignored: IllegalArgumentException) {
                    unavailable()
                } catch (ignored: IllegalStateException) {
                    unavailable()
                } catch (ignored: UnsupportedOperationException) {
                    unavailable()
                }
                return true
            }
            if (bind()) return
            view.viewTreeObserver.addOnGlobalLayoutListener(
                object : ViewTreeObserver.OnGlobalLayoutListener {
                    override fun onGlobalLayout() {
                        if (bind()) view.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    }
                },
            )
        }

        private fun analysis(target: Size): ImageAnalysis {
            analysisUseCase?.clearAnalyzer()
            val selector =
                ResolutionSelector
                    .Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(ResolutionStrategy(target, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                    .build()
            val builder =
                ImageAnalysis
                    .Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setResolutionSelector(selector)
            return builder
                .build()
                .also { analysis ->
                    analysisUseCase = analysis
                    analysis.setAnalyzer(analyzerExecutor) { image ->
                        try {
                            read(image)
                        } finally {
                            image.close()
                        }
                    }
                }
        }

        @Volatile private var corner = false

        /** Story 10.21: the calibration phase is shown, where the torch may be lit. */
        @Volatile private var calibrating = false

        override fun calibrationMode(enabled: Boolean) {
            calibrating = enabled
        }

        override fun cornerMode(enabled: Boolean) {
            corner = enabled
        }

        @VisibleForTesting
        internal fun read(image: ImageProxy) {
            // GH #499: read before the size, so a resize after this point marks this frame stale.
            val shownView = viewGeneration
            val (width, height) = viewSize
            // GH #477: read before the mode and the held state, so a release after this point drops this frame's post.
            val generation = cubeGeneration
            continuous?.let { engine ->
                applyTorch(force = false)
                var cube: CubeFrame = CubeFrame.Held
                var cubeFrameWidth = 0
                var cubeFrameHeight = 0
                if (analyzing()) {
                    cube = CubeFrame.Unread
                    // GH #406: the timed analyzer interval spans conversion, processing, frameDone and delivery.
                    engine.analyzerStart()
                    try {
                        // Story 10.34: the analyzer time of the frame and its geometry go to a recording tap as primitives.
                        val start = System.nanoTime()
                        val info = image.imageInfo
                        val rotation = info.rotationDegrees
                        val timestamp = info.timestamp
                        val imageWidth = image.width
                        val imageHeight = image.height
                        // GH #415: the detector, fitter and sampler read the whole frame; the crop only maps points to the preview.
                        val frame = with(FrameReader) { image.asFullYuvFrame() }
                        engine.holdColor(cubeColorHeld)
                        // Story 10.37 E9: the persisted calibration and the torch state the camera last reported applied, when
                        // the frame is processed, go with the frame.
                        val result =
                            engine.processFrame(
                                frame,
                                rotation,
                                width,
                                height,
                                savedCalibration(),
                                appliedTorch == true,
                                timestamp,
                            )
                        val analyzerNs = System.nanoTime() - start
                        // The recorded geometry is the region the detector read.
                        engine.frameDone(
                            timestamp,
                            analyzerNs,
                            rotation,
                            imageWidth,
                            imageHeight,
                            frame.left,
                            frame.top,
                            frame.right,
                            frame.bottom,
                        )
                        deliver(
                            ScanFrame(
                                EMPTY_STATS,
                                rotation,
                                continuous = result,
                                viewCurrent = { shownView == viewGeneration && previewLaidOut },
                            ),
                        )
                        cubeFrameWidth = imageWidth
                        cubeFrameHeight = imageHeight
                        // GH #477: a completion or twist delivered just now holds analysis, so the metering goes at once.
                        cube =
                            when {
                                !analyzing() -> CubeFrame.Held
                                result.analysed -> CubeFrame.Read(result.cubeRegion)
                                else -> CubeFrame.Unread
                            }
                    } catch (_: Exception) {
                        // GH #438: a malformed/recycled ImageProxy or unexpected pipeline exception drops only this frame.
                        engine.countFailedFrame()
                        // GH #390: when every frame fails, none would ever tell the screen that the detector is gone.
                        if (engine.detectorUnavailable) deliver(ScanFrame(EMPTY_STATS, 0, detectorFailed = true))
                    } finally {
                        engine.analyzerEnd()
                    }
                }
                postCubeFrame(generation, cube, cubeFrameWidth, cubeFrameHeight)
                postExposure(generation)
                return
            }
            // GH #477: a cancel that failed on leaving continuous is tried again on later frames.
            if (cubeCancelPending) postCubeFrame(generation, CubeFrame.Held, 0, 0)
            // GH #473: an index that could not be restored on leaving continuous is retried here.
            if (exposureOwed) postExposure(generation)
            val rotation = image.imageInfo.rotationDegrees
            val crop = image.cropRect
            val grid = ViewfinderGrid.inFrame(width.toDouble(), height.toDouble(), crop.left, crop.top, crop.right, crop.bottom, rotation)
            if (corner) {
                meteringGrid = MeteringGrid(image.width, image.height, grid)
                val detector = cornerDetector.orElse(CornerLocator)
                val reading =
                    CornerReader.read(
                        with(FrameReader) { image.asYuvFrame() },
                        CornerGuide(grid, rotation),
                        detector,
                    )
                applyTorch(force = false)
                val viewQuads =
                    reading.frameQuads.map { quad ->
                        quad.map { p ->
                            val (vx, vy) =
                                ViewfinderGrid.frameToViewFraction(
                                    p.x,
                                    p.y,
                                    width.toDouble(),
                                    height.toDouble(),
                                    crop.left,
                                    crop.top,
                                    crop.right,
                                    crop.bottom,
                                    rotation,
                                )
                            CornerPoint(vx, vy)
                        }
                    }
                deliver(ScanFrame(EMPTY_STATS, rotation, corner = reading.copy(normalizedQuads = viewQuads)))
                return
            }
            // Story 10.21: the calibration phase keeps the torch as wanted (re-applied when it drifted after a reopen).
            if (calibrating) applyTorch(force = false)
            val reading = FrameReader.locate(image, grid, rotation)
            val samplingSquare = reading.samplingSquare(grid)
            meteringGrid = MeteringGrid(image.width, image.height, samplingSquare)
            val lattice = reading.lattice
            ScanDiagnostics.onFrame(reading.stats, SystemClock.elapsedRealtime(), lattice.scale, lattice.dx, lattice.dy, lattice.score)
            deliver(ScanFrame(reading.stats, rotation) { FrameReader.centerRing(image, samplingSquare) })
        }

        /**
         * AF/AE/AWB on the accepted Guided face lattice, falling back to the drawn grid when the frame is rejected.
         * Corner mode uses the drawn grid for centre metering. The point's size is a share of the frame's longer side, so the metered
         * region stays inside the grid. The lock cancels after [METERING_LOCK_SECONDS] so continuous AF resumes when the
         * cube moves nearer or farther (PO 2026-11-16).
         */
        private fun meterOnGrid() {
            val grid = meteringGrid ?: return
            val analysis = analysisUseCase ?: return
            val bound = camera ?: return
            val centre = centreMeteringRegion(grid.square, grid.width, grid.height)
            val factory = SurfaceOrientedMeteringPointFactory(grid.width.toFloat(), grid.height.toFloat(), analysis)
            val action =
                try {
                    meteringAction(factory, centre)
                } catch (ignored: IllegalStateException) {
                    // The analysis use case is no longer bound: nothing to meter.
                    return
                }
            startGridMetering { bound.cameraControl.startFocusAndMetering(action) }
        }

        /** [start]s a grid metering action (Guided, calibration, Case capture). */
        @VisibleForTesting
        internal fun startGridMetering(start: () -> Unit) {
            // GH #477: outside continuous it replaces the cube regions, so a cube cancel still owed would cancel it instead.
            if (continuous == null && cubeCancelPending) rebindCubeMetering()
            start()
        }

        companion object {
            const val METERING_LOCK_SECONDS = 3L

            /** GH #473: a refused exposure call is retried on a later frame, at most this often. */
            const val EXPOSURE_RETRY_MS = 1_000L

            /**
             * Whether the torch is physically lit: only on a camera with a flash unit, when wanted and not suspended (the
             * app in the background), and only in a view that may light it: Case capture's corner view, the calibration
             * phase or the continuous Quick Scan (Story 10.32).
             */
            internal fun torchLit(
                hasFlash: Boolean,
                wanted: Boolean,
                suspended: Boolean,
                corner: Boolean,
                calibrating: Boolean,
                continuous: Boolean,
            ): Boolean = hasFlash && wanted && !suspended && (corner || calibrating || continuous)

            /** The torch is re-applied at most this often when it drifted from what is wanted. */
            const val TORCH_RETRY_MS = 1000L

            /** The grid-centre metering region (today's point): the drawn grid's square on a [width]×[height] frame. */
            internal fun centreMeteringRegion(
                square: GridSquare,
                width: Int,
                height: Int,
            ): MeteringRegion =
                MeteringRegion(
                    square.left + square.side / 2,
                    square.top + square.side / 2,
                    square.side / maxOf(width, height),
                )

            /** The one metering action Quick Scan starts on [region]: [meteringFlags], cancelled after [METERING_LOCK_SECONDS]. */
            internal fun meteringAction(
                factory: androidx.camera.core.MeteringPointFactory,
                region: MeteringRegion,
            ): FocusMeteringAction =
                FocusMeteringAction
                    .Builder(
                        factory.createPoint(region.x.toFloat(), region.y.toFloat(), region.size.toFloat().coerceIn(0f, 1f)),
                        meteringFlags(),
                    ).setAutoCancelDuration(METERING_LOCK_SECONDS, TimeUnit.SECONDS)
                    .build()

            /** Every Guided, calibration and Case capture metering request meters AF, AE and AWB. */
            internal fun meteringFlags(): Int = FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB

            /** GH #477: the cube meters exposure, and focus too when [focus]; white balance is left alone. */
            internal fun cubeMeteringFlags(focus: Boolean): Int =
                if (focus) FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AF else FocusMeteringAction.FLAG_AE

            /**
             * GH #477: the continuous Quick Scan's metering action on the cube. It is never cancelled by CameraX: its default
             * cancel would swing exposure back to the whole frame between actions, so [CubeMetering] decides when to cancel.
             */
            internal fun cubeMeteringAction(
                factory: MeteringPointFactory,
                region: MeteringRegion,
                focus: Boolean,
            ): FocusMeteringAction =
                FocusMeteringAction
                    .Builder(
                        factory.createPoint(region.x.toFloat(), region.y.toFloat(), region.size.toFloat().coerceIn(0f, 1f)),
                        cubeMeteringFlags(focus),
                    ).disableAutoCancel()
                    .build()
        }
    }

/**
 * Whether [state] means the camera cannot be used (GH #158): only a CRITICAL error (disabled, fatal, Do Not Disturb,
 * stream configuration, removed). A RECOVERABLE one (in use, max cameras in use) keeps the viewfinder; CameraX retries
 * the open when the other client releases the camera.
 */
internal fun cameraUnavailable(state: CameraState): Boolean = state.error?.type == CameraState.ErrorType.CRITICAL

/**
 * The ImageAnalysis target for a [viewWidth]×[viewHeight] viewport (GH #158): 640×480 (CameraX's default) when its long
 * to short ratio is at most 4:3 or the size is unknown, else 1280×960, so a narrow pane's crop still gives the 12×12
 * lattice cells of a useful size (a 3.15:1 pane: ~406 px short side instead of ~203 px). GH #415: in the [continuous]
 * Quick Scan, which reads the whole frame, always [FULL_FRAME_ANALYSIS], whatever the pane.
 */
internal fun analysisTarget(
    viewWidth: Int,
    viewHeight: Int,
    continuous: Boolean = false,
): Size {
    if (continuous) return FULL_FRAME_ANALYSIS
    val long = maxOf(viewWidth, viewHeight)
    val short = minOf(viewWidth, viewHeight)
    // long / short > 4 / 3, in integers.
    return if (short > 0 && long * 3 > short * 4) LARGE_ANALYSIS else DEFAULT_ANALYSIS
}

private val DEFAULT_ANALYSIS = Size(640, 480)
private val LARGE_ANALYSIS = Size(1280, 960)

/**
 * GH #415: the continuous Quick Scan's analysis size, independent of the pane: the S24 FE phone-portrait size that worked,
 * leaving source pixels for a later tracked-cube crop (#407); the model input stays 256×256.
 */
internal val FULL_FRAME_ANALYSIS = Size(1280, 960)

/** A metering point on the analysis frame: centre ([x], [y]) in pixels, [size] a share of the frame's longer side. */
internal data class MeteringRegion(
    val x: Double,
    val y: Double,
    val size: Double,
)

private class MeteringGrid(
    val width: Int,
    val height: Int,
    val square: GridSquare,
)

/**
 * Unbinds those of [ours] still bound and reports whether any were (GH #276). Use cases another scan took over were already
 * unbound by its bind, so a late stop releases nothing and leaves the newer camera alone.
 */
internal fun <T> releaseOwnUseCases(
    ours: List<T>,
    isBound: (T) -> Boolean,
    unbind: (List<T>) -> Unit,
): Boolean {
    val still = ours.filter(isBound)
    if (still.isNotEmpty()) unbind(still)
    return still.isNotEmpty()
}
