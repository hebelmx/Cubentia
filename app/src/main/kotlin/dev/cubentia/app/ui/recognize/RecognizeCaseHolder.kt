package dev.cubentia.app.ui.recognize

import dev.cubentia.application.usecase.RecognizeCase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One catalog's Recognize matcher (GH #505): nothing is built until [get] is first called, the build runs on
 * [dispatcher], never on the caller's thread, and its result (null when it cannot be built) is kept. A caller
 * cancelled during the build does not make the next one build again.
 */
internal class RecognizeCaseHolder(
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    build: () -> RecognizeCase?,
) {
    private val matcher by lazy(build)

    suspend fun get(): RecognizeCase? = withContext(dispatcher) { matcher }
}
