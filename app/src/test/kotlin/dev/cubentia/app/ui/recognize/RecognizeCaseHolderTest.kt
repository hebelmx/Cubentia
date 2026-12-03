package dev.cubentia.app.ui.recognize

import dev.cubentia.application.usecase.RecognizeCase
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

class RecognizeCaseHolderTest {
    private val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
    private val builds = CopyOnWriteArrayList<Thread>()

    @Test
    fun nothingIsBuiltUntilAskedThenOnceOffTheCallerThread() =
        withWorker { worker, dispatcher ->
            val holder =
                RecognizeCaseHolder(dispatcher) {
                    builds += Thread.currentThread()
                    RecognizeCase.of(bundle.cases, bundle.algorithms)
                }
            assertEquals(emptyList<Thread>(), builds)
            runBlocking {
                val all = List(3) { async { holder.get() } }.awaitAll()
                assertNotNull(all.first())
                all.forEach { assertSame(all.first(), it) }
                assertSame(all.first(), holder.get())
            }
            assertEquals(listOf(worker()), builds)
        }

    @Test
    fun aCatalogThatCannotBuildGivesNullAndIsNotRetried() =
        withWorker { _, dispatcher ->
            val holder =
                RecognizeCaseHolder(dispatcher) {
                    builds += Thread.currentThread()
                    RecognizeCase.of(bundle.cases, emptyList())
                }
            runBlocking {
                assertNull(holder.get())
                assertNull(holder.get())
            }
            assertEquals(1, builds.size)
        }

    @Test
    fun theDefaultDispatcherBuildsOffTheCallerThread() {
        val holder =
            RecognizeCaseHolder {
                builds += Thread.currentThread()
                RecognizeCase.of(bundle.cases, bundle.algorithms)
            }
        val caller =
            runBlocking {
                assertNotNull(holder.get())
                Thread.currentThread()
            }
        assertNotSame(caller, builds.single())
    }

    private fun withWorker(block: (() -> Thread, kotlinx.coroutines.CoroutineDispatcher) -> Unit) {
        val executor = Executors.newSingleThreadExecutor()
        try {
            block({ executor.submit<Thread> { Thread.currentThread() }.get() }, executor.asCoroutineDispatcher())
        } finally {
            executor.shutdown()
        }
    }
}
