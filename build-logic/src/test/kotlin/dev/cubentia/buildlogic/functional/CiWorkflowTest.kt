package dev.cubentia.buildlogic.functional

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** ai-b3 (#119): PR CI compiles androidTest sources and guards shell-script line endings. */
class CiWorkflowTest {
    private val workflow = File("../.github/workflows/ci.yml").readText().replace("\r\n", "\n")

    private val onBlock = workflow.substringAfter("\non:\n").substringBefore("\n\n")

    /** Every required CI job (all jobs under `jobs:` except the retained `spikes` job). */
    private val gateJobs =
        Regex("""(?ms)^  ([a-zA-Z0-9_-]+):\n(.*?)(?=^  \S|\z)""")
            .findAll(workflow.substringAfter("\njobs:\n"))
            .filter { it.groupValues[1] != "spikes" }
            .map { it.groupValues[1] to it.groupValues[2] }
            .toList()

    private val runs =
        gateJobs.flatMap { (_, body) ->
            Regex("""(?m)^\s*(?:-\s+)?run:\s*(.+)$""").findAll(body).map { it.groupValues[1] }.toList()
        }

    @Test
    fun `ci triggers on pull requests`() {
        assertTrue(Regex("""(?m)^  pull_request:""").containsMatchIn(onBlock), onBlock)
    }

    @Test
    fun `build job compiles androidTest Kotlin`() {
        assertTrue(runs.any { it.contains(":app:compileDebugAndroidTestKotlin") }, runs.toString())
    }

    @Test
    fun `build job runs the shell-script LF guard`() {
        assertTrue(runs.any { it.contains(".github/scripts/check-sh-eol.sh") }, runs.toString())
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

    /** Story 10.34: the fixture-writer guards and the fixture size gate run on every PR. */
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

    /** Each step across the required CI jobs, from its `- ` line to the next one. */
    private val steps =
        gateJobs.flatMap { (_, body) ->
            body.split(Regex("""(?m)^(?=      - )""")).filter { it.startsWith("      - ") }
        }

    @Test
    fun `the new gates can neither be skipped nor ignored`() {
        gateJobs.forEach { (name, body) ->
            val header = body.substringBefore("\n    steps:")
            assertTrue(!Regex("""(?m)^\s+if:""").containsMatchIn(header), "job $name has a conditional if:\n$header")
            assertTrue(!header.contains("continue-on-error"), "job $name has continue-on-error:\n$header")
        }
        listOf(
            ":app:compileDebugAndroidTestKotlin",
            "check-sh-eol.sh",
            ":app:assembleCornerR8AndroidTest",
            ":app:checkCornerR8FixtureWriter",
            ":app:checkRelease011FixtureWriter",
        ).forEach { marker ->
            val step = steps.singleOrNull { it.contains(marker) } ?: error("no single CI step runs $marker")
            assertTrue(!step.contains("continue-on-error"), step)
            assertTrue(!Regex("""(?m)^\s+if:""").containsMatchIn(step), step)
        }
    }
}
