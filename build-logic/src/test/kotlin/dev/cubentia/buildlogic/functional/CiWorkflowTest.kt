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
        listOf(":app:checkReleaseFixtureWriter", ":app:checkBenchmarkFixtureWriter", ":checkFixtureSize").forEach { task ->
            assertTrue(gate.contains(task), "dry-run gate list lacks $task")
        }
        assertTrue(
            runs.any { it.contains("-Pcubentia.cornerR8=true") && it.contains(":app:checkCornerR8FixtureWriter") },
            runs.toString(),
        )
        assertTrue(
            runs.any { it.contains("-Pcubentia.release011=true") && it.contains(":app:checkRelease011FixtureWriter") },
            runs.toString(),
        )
    }

    @Test
    fun `the required gate steps can neither be skipped nor ignored`() {
        listOf(
            ":app:compileDebugAndroidTestKotlin",
            "check-sh-eol.sh",
            ":app:assembleCornerR8AndroidTest",
            ":app:checkCornerR8FixtureWriter",
            ":app:checkRelease011FixtureWriter",
            "./gradlew :app:checkPrivacyFacts",
        ).forEach { marker ->
            val step = steps.singleOrNull { it.contains(marker) } ?: error("no single CI step runs $marker")
            assertTrue(!step.contains("continue-on-error"), step)
            assertTrue(!Regex("""(?m)^\s+if:""").containsMatchIn(step), step)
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
}
