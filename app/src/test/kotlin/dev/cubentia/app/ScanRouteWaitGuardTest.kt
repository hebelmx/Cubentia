package dev.cubentia.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * GH #497 (after GH #400): a scan route test that waits with a bare `waitUntil` neither runs the paused main looper nor
 * applies pending snapshot writes, so it can hang. The route tests wait only through `awaitSynced`, whose every poll
 * calls `waitForIdle`.
 */
class ScanRouteWaitGuardTest {
    private val testDebug = File("src/testDebug/kotlin")

    private fun File.code() = readText().replace("\r\n", "\n")

    @Test
    fun scanRouteTestsHaveNoBareWaitUntil() {
        val routeTests = testDebug.walkTopDown().filter { it.isFile && it.name.endsWith("RouteTest.kt") }.toList()
        assertTrue("no *RouteTest.kt under ${testDebug.absolutePath}", routeTests.isNotEmpty())
        val offenders =
            routeTests.flatMap { file ->
                file
                    .code()
                    .lines()
                    .withIndex()
                    .filter { (_, line) -> Regex("""\bwaitUntil\w*\b""").containsMatchIn(line) }
                    .map { (index, line) -> "${file.path}:${index + 1}: ${line.trim()}" }
            }
        assertEquals("wait with awaitSynced instead", emptyList<String>(), offenders)
    }

    @Test
    fun theSyncedWaitCallsWaitForIdleInsideItsPoll() {
        val helper = File(testDebug, "dev/cubentia/app/ScanCameraWait.kt").code()
        val poll =
            Regex("""(?s)fun ComposeTestRule\.awaitSynced\(.*?waitUntil\(10_000\) \{(.*?)\n    }""")
                .find(helper)
                ?.groupValues
                ?.get(1)
        assertTrue("awaitSynced must poll with waitForIdle() before its condition:\n$helper", poll != null)
        val idle = poll!!.indexOf("waitForIdle()")
        assertTrue("awaitSynced must call waitForIdle() inside its poll:\n$poll", idle >= 0)
        assertTrue("waitForIdle() must run before the condition:\n$poll", idle < poll.indexOf("condition()"))
    }
}
