package dev.cubentia.buildlogic.functional

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Guards `.github/workflows/ci.yml` and `.github/scripts/classify-changes.sh`:
 * - PR CI runs a 3-tier pipeline with a single unconditional Gatekeeper (`build` / `Build and gates`).
 * - Tier 1 runs on every PR/push (shell-script LF guard, wrapper validation, safe-by-default classifier).
 * - Tier 2 runs `:app:checkPrivacyFacts` when `docs/privacy-facts.json` changes without code changes.
 * - Tier 3 runs all code/build/test/R8/fixture/policy gates in parallel with no step-level `if:` or `continue-on-error`.
 */
class CiWorkflowTest {
    private val workflow = File("../.github/workflows/ci.yml").readText().replace("\r\n", "\n")

    private val releaseWorkflow = File("../.github/workflows/release.yml").readText().replace("\r\n", "\n")

    private val onBlock = workflow.substringAfter("\non:\n").substringBefore("\n\n")

    /** All jobs under `jobs:` as (id, body) pairs. */
    private val allJobs =
        Regex("""(?ms)^  ([a-zA-Z0-9_-]+):\n(.*?)(?=^  \S|\z)""")
            .findAll(workflow.substringAfter("\njobs:\n"))
            .map { it.groupValues[1] to it.groupValues[2] }
            .toList()

    /** Every required CI job except the retained `spikes` job. */
    private val gateJobs = allJobs.filter { it.first != "spikes" }

    private val runs =
        gateJobs.flatMap { (_, body) ->
            Regex("""(?m)^\s*(?:-\s+)?run:\s*(.+)$""").findAll(body).map { it.groupValues[1] }.toList()
        }

    /** Each step across the required CI jobs, from its `- ` line to the next one. */
    private val steps =
        gateJobs.flatMap { (_, body) ->
            body.split(Regex("""(?m)^(?=      - )""")).filter { it.startsWith("      - ") }
        }

    @Test
    fun `ci triggers on pull requests`() {
        assertTrue(Regex("""(?m)^  pull_request:""").containsMatchIn(onBlock), onBlock)
    }

    @Test
    fun `ci compiles androidTest Kotlin`() {
        assertTrue(runs.any { it.contains(":app:compileDebugAndroidTestKotlin") }, runs.toString())
    }

    @Test
    fun `ci runs the shell-script LF guard unconditionally in Tier 1`() {
        val tier1 = allJobs.single { it.first == "static-checks" }.second
        val header = tier1.substringBefore("\n    steps:")
        assertTrue(!Regex("""(?m)^\s+if:""").containsMatchIn(header), header)
        assertTrue(tier1.contains(".github/scripts/check-sh-eol.sh"), tier1)
    }

    @Test
    fun `ci assembles the cornerR8 build type and its androidTest APK`() {
        assertTrue(
            runs.any {
                it.contains("-Pcubentia.cornerR8=true") && it.contains(":app:assembleCornerR8 ") &&
                    it.contains(":app:assembleCornerR8AndroidTest") && !it.contains("connected")
            },
            runs.toString(),
        )
    }

    /** Story 10.34: the fixture-writer guards and the fixture size gate run on every code PR. */
    @Test
    fun `ci runs the fixture-writer guards and the fixture size gate`() {
        val gate = steps.single { it.contains("Verify build wires the gates") }
        listOf(":app:checkReleaseFixtureWriter", ":app:checkBenchmarkFixtureWriter", ":checkFixtureSize", ":checkContinuousFrames")
            .forEach { task -> assertTrue(gate.contains(task), "dry-run gate list lacks $task") }
        // GH #498: in Tier 1, since a change under docs/evidence/ alone skips Tier 3.
        val tier1 = allJobs.single { it.first == "static-checks" }.second
        assertTrue(tier1.contains("python3 tools/continuous-session-copy.py check"), tier1)
        assertTrue(tier1.contains("python3 tools/test_continuous_session_copy.py"), tier1)
        assertTrue(
            runs.any { it.contains("-Pcubentia.cornerR8=true") && it.contains(":app:checkCornerR8FixtureWriter") },
            runs.toString(),
        )
        assertTrue(
            runs.any { it.contains("-Pcubentia.release011=true") && it.contains(":app:checkRelease011FixtureWriter") },
            runs.toString(),
        )
    }

    /** GitHub #506: the projected camera size, the release011 gates and the center-model tests run on every code PR. */
    @Test
    fun `ci runs the camera size check, the release011 gates and the center-model tests`() {
        val releaseJob = allJobs.single { it.first == "app-release-checks" }.second
        assertTrue(releaseJob.contains(":app:checkCameraSize "), releaseJob)
        val release011 =
            runs.singleOrNull { it.contains("-Pcubentia.release011=true") } ?: error("no single release011 run: $runs")
        val tasks = release011.split(' ')
        listOf("Size", "ElfAlignment", "MergedManifest", "CameraClasspath", "ShadowReader", "FixtureWriter", "SdkDenylist")
            .forEach { gate -> assertTrue(":app:checkRelease011$gate" in tasks, "release011 run lacks $gate: $release011") }
        assertTrue(allJobs.single { it.first == "r8-and-release011" }.second.contains(release011), release011)
        assertTrue(runs.any { it.trim() == CENTER_MODEL_TESTS }, runs.toString())
    }

    @Test
    fun `the required gate steps can neither be skipped nor ignored`() {
        listOf(
            ":app:compileDebugAndroidTestKotlin",
            "check-sh-eol.sh",
            "continuous-session-copy.py check",
            ":app:assembleCornerR8AndroidTest",
            ":app:checkCornerR8FixtureWriter",
            ":app:checkRelease011FixtureWriter",
            ":app:checkRelease011Size",
            ":app:checkRelease011ElfAlignment",
            ":app:checkRelease011MergedManifest",
            ":app:checkRelease011CameraClasspath",
            ":app:checkRelease011ShadowReader",
            ":app:checkRelease011SdkDenylist",
            ":app:checkCameraSize",
            CENTER_MODEL_TESTS,
            GHOST_PIXEL_TEST,
            "./gradlew :app:checkPrivacyFacts",
            RELEASE_LINT_AND_ALIGNMENT,
            RELEASE_UNIT_TESTS,
        ).forEach { marker ->
            val step = steps.singleOrNull { it.contains(marker) } ?: error("no single CI step runs $marker")
            assertTrue(!step.contains("continue-on-error"), step)
            assertTrue(!Regex("""(?m)^\s+if:""").containsMatchIn(step), step)
        }
    }

    /** GH #500: release lint, release unit tests and the release and benchmark 16 KB alignment run on every code PR. */
    @Test
    fun `ci runs the release lint, release unit tests and library alignment checks`() {
        val job = allJobs.single { it.first == "app-release-checks" }.second
        listOf(RELEASE_LINT_AND_ALIGNMENT, RELEASE_UNIT_TESTS).forEach { assertTrue(job.contains(it), "job lacks $it") }
        val gate = steps.single { it.contains("Verify build wires the gates") }
        listOf(":app:checkReleaseElfAlignment", ":app:checkBenchmarkElfAlignment").forEach { task ->
            assertTrue(gate.contains(task), "dry-run gate list lacks $task")
        }
        // The property adds a test activity to release, so no run that builds a shipped artifact may carry it.
        val optIn = runs.single { it.contains("cubentia.releaseUnitTests") }
        assertEquals(RELEASE_UNIT_TESTS, optIn.trim())
        assertTrue("cubentia.releaseUnitTests" !in releaseWorkflow, "release.yml must not opt in")
    }

    /** GH #559: the ghost-outline pixel test runs on every code PR, not only compiles, and its failure blocks the merge. */
    @Test
    fun `ci runs the ghost outline pixel test on an emulator and gates on it`() {
        val job = allJobs.single { it.first == "ghost-outline-pixels" }.second
        assertTrue(job.contains("if: needs.static-checks.outputs.tier3 == 'true'"), job)
        assertTrue(job.contains("reactivecircus/android-emulator-runner@"), job)
        assertTrue(
            job.contains(
                "script: ./gradlew :app:connectedDebugAndroidTest " +
                    "-Pandroid.testInstrumentationRunnerArguments.class=$GHOST_PIXEL_TEST",
            ),
            job,
        )
        // A renamed or moved class would leave a run that selects no test.
        assertTrue(File("../app/src/androidTest/kotlin/${GHOST_PIXEL_TEST.replace('.', '/')}.kt").isFile)
        val gatekeeper = allJobs.single { it.first == "build" }.second
        assertTrue(gatekeeper.contains("\"ghost-outline-pixels:\${{ needs.ghost-outline-pixels.result }}\""), gatekeeper)
    }

    @Test
    fun `the release workflow runs the cornerR8 sticker detector tests and uploads only after them`() {
        val jobs =
            Regex("""(?ms)^  ([a-zA-Z0-9_-]+):\n(.*?)(?=^  \S|\z)""")
                .findAll(releaseWorkflow.substringAfter("\njobs:\n"))
                .associate { it.groupValues[1] to it.groupValues[2] }
        val instrumentation = jobs.getValue("instrumentation")
        assertTrue(
            Regex("""(?m)^\s+bash \.github/scripts/run-cornerr8-instrumentation\.sh emulator-5554$""")
                .containsMatchIn(instrumentation),
            instrumentation,
        )
        assertTrue("continue-on-error" !in instrumentation, instrumentation)
        assertTrue(!Regex("""(?m)^    if:""").containsMatchIn(instrumentation), instrumentation)
        val needs =
            Regex("""(?m)^    needs: \[(.*)]$""")
                .find(jobs.getValue("upload"))
                ?.groupValues
                ?.get(1)
                .orEmpty()
        assertTrue("instrumentation" in needs.split(", "), jobs.getValue("upload"))
        val script = File("../.github/scripts/run-cornerr8-instrumentation.sh").readText()
        listOf(":app:connectedCornerR8AndroidTest", "LiteRtStickerCenterDetectorDeviceTest", "\"skipped\"").forEach {
            assertTrue(script.contains(it), "script lacks $it")
        }
    }

    @Test
    fun `a failed app release job uploads its test results and reports`() {
        val job = allJobs.single { it.first == "app-release-checks" }.second
        val upload =
            job
                .split(Regex("""(?m)^(?=      - )"""))
                .singleOrNull { it.contains("actions/upload-artifact") } ?: error("app-release-checks uploads no artifact")
        assertTrue(Regex("""(?m)^\s+if:\s*failure\(\)""").containsMatchIn(upload), upload)
        listOf("app/build/test-results", "app/build/reports/tests", "app/build/reports/lint-results-release").forEach {
            assertTrue(upload.contains(it), "upload step lacks $it: $upload")
        }
    }

    @Test
    fun `a failed app test job uploads its test results and reports`() {
        val job = allJobs.single { it.first == "app-debug-checks" }.second
        val upload =
            job
                .split(Regex("""(?m)^(?=      - )"""))
                .singleOrNull { it.contains("actions/upload-artifact") } ?: error("app-debug-checks uploads no artifact")
        assertTrue(Regex("""(?m)^\s+if:\s*failure\(\)""").containsMatchIn(upload), upload)
        listOf("app/build/test-results", "app/build/reports/tests", "retention-days: 7", "if-no-files-found: ignore").forEach {
            assertTrue(upload.contains(it), "upload step lacks $it: $upload")
        }
    }

    @Test
    fun `gatekeeper build job runs always and depends on every tier job`() {
        val gatekeeper = allJobs.single { it.first == "build" }.second
        assertTrue(gatekeeper.contains("name: Build and gates"), gatekeeper)
        assertTrue(Regex("""(?m)^\s+if:\s*always\(\)""").containsMatchIn(gatekeeper), gatekeeper)
        allJobs.map { it.first }.filter { it != "build" }.forEach { jobId ->
            assertTrue(gatekeeper.contains("- $jobId"), "Gatekeeper `build` job does not depend on `$jobId`")
        }
    }

    @Test
    fun `change classifier routes pure docs, compliance docs, test inputs, and code safely`() {
        fun classify(vararg paths: String): Map<String, String> {
            val process =
                ProcessBuilder("bash", "../.github/scripts/classify-changes.sh", "--stdin")
                    .redirectErrorStream(true)
                    .start()
            process.outputStream.bufferedWriter().use { w ->
                paths.forEach { w.appendLine(it) }
            }
            val output = process.inputStream.bufferedReader().readText()
            assertEquals(0, process.waitFor(), output)
            return output
                .lineSequence()
                .filter { '=' in it }
                .associate { it.substringBefore('=') to it.substringAfter('=') }
        }

        // Pure docs -> Tier 1 only
        assertEquals(
            mapOf("tier2" to "false", "tier3" to "false"),
            classify("README.md", "AGENTS.md", "docs/ARCHITECTURE.md", "_bmad-output/implementation-artifacts/sprint-status.yaml"),
        )
        // Contract/compliance doc -> Tier 2 (no Tier 3)
        assertEquals(
            mapOf("tier2" to "true", "tier3" to "false"),
            classify("docs/privacy-facts.json", "docs/release.md"),
        )
        // Test input under docs/ -> Tier 3
        assertEquals(
            mapOf("tier2" to "true", "tier3" to "true"),
            classify("docs/evidence/quick-scan-2026-11-22/bursts/burst1.jpg"),
        )
        // Fixtures, code, workflows, and empty/unknown -> Tier 3
        assertEquals(mapOf("tier2" to "true", "tier3" to "true"), classify("Fixtures/continuous/s1/meta.json"))
        assertEquals(mapOf("tier2" to "true", "tier3" to "true"), classify("app/src/main/kotlin/Main.kt"))
        assertEquals(mapOf("tier2" to "true", "tier3" to "true"), classify(".github/workflows/ci.yml"))
        assertEquals(mapOf("tier2" to "true", "tier3" to "true"), classify())
    }

    private companion object {
        const val GHOST_PIXEL_TEST = "dev.cubentia.app.render.CubeGhostOutlinePixelTest"
        const val CENTER_MODEL_TESTS = "python3 -m unittest discover -s tools/center-model -p 'test_*.py'"
        const val RELEASE_LINT_AND_ALIGNMENT =
            "./gradlew :app:lintRelease :app:checkReleaseElfAlignment :app:checkBenchmarkElfAlignment"
        const val RELEASE_UNIT_TESTS = "./gradlew -Pcubentia.releaseUnitTests=true :app:testReleaseUnitTest"
    }
}
