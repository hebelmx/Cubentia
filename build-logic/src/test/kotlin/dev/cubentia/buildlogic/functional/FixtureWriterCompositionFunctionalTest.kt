package dev.cubentia.buildlogic.functional

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Story 10.34 (AD-9 Frames): `check<Variant>FixtureWriter` passes every non-debuggable variant of the tree and fails one
 * carrying a class of the debug-only continuous-session writer package `dev/cubentia/app/camera/session/`.
 */
class FixtureWriterCompositionFunctionalTest {
    private fun fixture(name: String) = AndroidFixture("fixture-writer-$name", plugins = listOf("cubentia.release", "cubentia.quality"))

    @Test
    fun `release, benchmark, release011 and cornerR8 pass and check runs it`() {
        val f = fixture("pass")
        f.build(
            "checkReleaseFixtureWriter",
            "checkBenchmarkFixtureWriter",
            "-Pcubentia.release011=true",
            "checkRelease011FixtureWriter",
            "-Pcubentia.cornerR8=true",
            "checkCornerR8FixtureWriter",
        )
        val plan = f.build("check", "--dry-run").output
        assertTrue(":checkReleaseFixtureWriter " in plan, plan)
        assertTrue(":checkBenchmarkFixtureWriter " in plan, plan)
        assertTrue(":checkDebugFixtureWriter" !in plan, plan)
    }

    @Test
    fun `the check fails on a planted release writer class`() {
        val f = fixture("class")
        f.write(
            "src/release/java/dev/cubentia/app/camera/session/Planted.java",
            "package dev.cubentia.app.camera.session;\npublic class Planted {}\n",
        )
        val output = f.buildAndFail("checkReleaseFixtureWriter").output
        assertTrue("fixture-writer class dev/cubentia/app/camera/session/Planted.class" in output, output)
    }

    @Test
    fun `a debug-view class planted in shared code fails release`() {
        val f = fixture("debugview")
        f.write(
            "src/main/java/dev/cubentia/app/camera/DebugPeak.java",
            "package dev.cubentia.app.camera;\npublic class DebugPeak {}\n",
        )
        val output = f.buildAndFail("checkReleaseFixtureWriter").output
        assertTrue("debug-view class dev/cubentia/app/camera/DebugPeak.class" in output, output)
    }

    @Test
    fun `a writer-package class planted in shared code fails release, benchmark, release011 and cornerR8`() {
        val f = fixture("shared")
        f.write(
            "src/main/java/dev/cubentia/app/camera/session/Planted.java",
            "package dev.cubentia.app.camera.session;\npublic class Planted {}\n",
        )
        val output =
            f
                .buildAndFail(
                    "--continue",
                    "-Pcubentia.release011=true",
                    "-Pcubentia.cornerR8=true",
                    "checkReleaseFixtureWriter",
                    "checkBenchmarkFixtureWriter",
                    "checkRelease011FixtureWriter",
                    "checkCornerR8FixtureWriter",
                ).output
        listOf("release", "benchmark", "release011", "cornerR8").forEach { variant ->
            assertTrue("fixture-writer guard failed for variant $variant " in output, output)
        }
        assertTrue("fixture-writer class dev/cubentia/app/camera/session/Planted.class" in output, output)
    }
}
