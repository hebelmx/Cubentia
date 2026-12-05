package dev.cubentia.app.camera.debugview

import dev.cubentia.app.camera.ContinuousFrame
import dev.cubentia.app.camera.continuous.ContinuousPipelineFrame

/** GH #498: a frame's layer as the debug overlay the debug probe makes. */
internal val ContinuousPipelineFrame.overlay: ContinuousDebugOverlay? get() = layer as ContinuousDebugOverlay?

internal val ContinuousFrame.overlay: ContinuousDebugOverlay? get() = layer as ContinuousDebugOverlay?
