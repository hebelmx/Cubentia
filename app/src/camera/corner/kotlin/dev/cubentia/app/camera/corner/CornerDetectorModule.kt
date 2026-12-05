package dev.cubentia.app.camera.corner

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.cubentia.app.camera.CornerDetector

/**
 * Binds the LiteRT 7-keypoint corner detector. Composed only into the `debug` and `cornerR8` build types, with
 * `CASE_RECOGNITION` above OFF there.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class CornerDetectorModule {
    @Binds
    internal abstract fun cornerDetector(impl: LiteRtCornerDetector): CornerDetector
}
