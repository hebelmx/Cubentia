package dev.cubentia.buildlogic.functional

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * GH #500: the XML guard of `.github/scripts/run-cornerr8-instrumentation.sh`, run from a copy of the script in a
 * temporary tree with stand-ins for Gradle, adb and the Pillow conversion.
 */
class RunCornerR8InstrumentationScriptTest {
    @TempDir
    lateinit var root: File

    private fun write(
        path: String,
        content: String,
    ): File =
        root.resolve(path).apply {
            parentFile.mkdirs()
            writeText(content)
        }

    private fun executable(
        path: String,
        content: String,
    ): File = write(path, content).apply { check(setExecutable(true)) { "cannot make $this executable" } }

    /** Runs the script against a class declaring two tests; [cases] is the XML Gradle leaves, `null` for none. */
    private fun run(
        cases: List<Pair<String, String>>?,
        gradleStatus: Int = 0,
        declaredTests: Int = 2,
    ): Pair<Int, String> {
        val script = write(SCRIPT, File("../$SCRIPT").readText())
        write(
            "app/src/androidTestDebug/kotlin/${TEST_CLASS.replace('.', '/')}.kt",
            (1..declaredTests).joinToString("") { "    @Test\n    fun case$it() {}\n" },
        )
        val report = root.resolve("stub-report.xml")
        if (cases != null) {
            val body =
                cases.joinToString("") { (name, child) ->
                    """<testcase name="$name" classname="$TEST_CLASS" time="0.1">$child</testcase>"""
                }
            report.writeText("<testsuites><testsuite>$body</testsuite></testsuites>")
        }
        executable(
            "gradlew",
            """
            #!/usr/bin/env bash
            mkdir -p $RESULTS
            if [ -f stub-report.xml ]; then cp stub-report.xml $RESULTS/TEST-stub.xml; fi
            exit $gradleStatus
            """.trimIndent() + "\n",
        )
        val adb = executable("stub-adb", "#!/usr/bin/env bash\nexit 0\n")
        // The PNG conversion (`-c`) is skipped; the guard itself runs on the real interpreter.
        val python =
            executable("stub-python", "#!/usr/bin/env bash\nif [ \"\$2\" = -c ]; then exit 0; fi\nexec python3 \"\$@\"\n")
        val process =
            ProcessBuilder("bash", script.path, "emulator-0000")
                .redirectErrorStream(true)
                .apply {
                    environment()["ADB"] = adb.path
                    environment()["PYTHON"] = python.path
                }.start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor(30, TimeUnit.SECONDS)) { "script timed out" }
        return process.exitValue() to output
    }

    private val passing = listOf("case1" to "", "case2" to "")

    private fun assertRejected(
        result: Pair<Int, String>,
        message: String,
    ) {
        val (exit, output) = result
        assertNotEquals(0, exit, output)
        assertTrue(message in output, output)
    }

    @Test
    fun `all declared cases passing exits zero`() {
        val (exit, output) = run(passing)
        assertEquals(0, exit, output)
        assertTrue("2/2 cases passed, none skipped" in output, output)
    }

    @Test
    fun `a skipped case fails`() = assertRejected(run(listOf("case1" to "", "case2" to "<skipped/>")), "case2: skipped")

    @Test
    fun `a failed case fails`() = assertRejected(run(listOf("case1" to "", "case2" to "<failure/>")), "case2: failure")

    @Test
    fun `a missing case fails`() = assertRejected(run(passing.take(1)), "1 cases passed")

    @Test
    fun `no XML report fails`() = assertRejected(run(null), "0 cases passed")

    @Test
    fun `a class without tests is reported`() = assertRejected(run(passing, declaredTests = 0), "declares 0")

    @Test
    fun `a failing Gradle run fails even with passing XML`() {
        val (exit, output) = run(passing, gradleStatus = 7)
        assertEquals(7, exit, output)
    }

    private companion object {
        const val SCRIPT = ".github/scripts/run-cornerr8-instrumentation.sh"
        const val RESULTS = "app/build/outputs/androidTest-results/connected/cornerR8"
        const val TEST_CLASS = "dev.cubentia.app.camera.LiteRtStickerCenterDetectorDeviceTest"
    }
}
