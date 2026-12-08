package dev.cubentia.buildlogic

import dev.cubentia.buildlogic.tasks.CheckFixtureSizeTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.Exec
import org.gradle.kotlin.dsl.register
import org.gradle.language.base.plugins.LifecycleBasePlugin

/**
 * Root-project fixture gates (Story 10.34): applies `base` so the root has `check`/`build`, and wires
 * `:checkFixtureSize` (15,000,000 B per continuous session, 60,000,000 B for `Fixtures/continuous/`, no LFS) and
 * `:checkContinuousFrames` (GH #498: committed session images blanked outside the camera preview) into `check`.
 */
class FixtureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) =
        with(target) {
            pluginManager.apply("base")
            val root = layout.projectDirectory.dir("Fixtures/continuous")
            val sizeCheck =
                tasks.register<CheckFixtureSizeTask>("checkFixtureSize") {
                    group = LifecycleBasePlugin.VERIFICATION_GROUP
                    description = "Fails when a checked-in continuous session or Fixtures/continuous/ is over its size limit."
                    rootPath.set(root.asFile.absolutePath)
                    fixtureFiles.from(root.asFileTree)
                    report.set(layout.buildDirectory.file("reports/cubentia/fixture-size.txt"))
                }
            // GH #498: no committed session image keeps the area outside the camera preview (stdlib Python only).
            val framesCheck =
                tasks.register<Exec>("checkContinuousFrames") {
                    group = LifecycleBasePlugin.VERIFICATION_GROUP
                    description = "Fails when a session image in the repository keeps pixels outside its recorded preview region."
                    commandLine("python3", "tools/continuous-session-copy.py", "check")
                    workingDir = layout.projectDirectory.asFile
                    // GH #498 gate limits: say what is missing instead of Exec's "A problem occurred starting process".
                    doFirst {
                        val path = System.getenv("PATH").orEmpty().split(java.io.File.pathSeparator)
                        if (path.none { java.io.File(it, "python3").canExecute() }) {
                            throw GradleException(
                                "checkContinuousFrames needs python3 on PATH (standard library only); " +
                                    "install it or run with -x checkContinuousFrames locally. CI always runs it.",
                            )
                        }
                    }
                }
            tasks.named(LifecycleBasePlugin.CHECK_TASK_NAME) { dependsOn(sizeCheck, framesCheck) }
            Unit
        }
}
