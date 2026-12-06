package dev.cubentia.app.ui

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One costly value, such as one catalog's last-layer matcher (GH #505, GH #559): nothing is built until [get] is first
 * called, the build runs on [dispatcher], never on the caller's thread, and its result (null when it cannot be built)
 * is kept. A caller cancelled during the build does not make the next one build again.
 */
internal class OffMainHolder<T>(
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    build: () -> T,
) {
    private val value by lazy(build)

    suspend fun get(): T = withContext(dispatcher) { value }
}
