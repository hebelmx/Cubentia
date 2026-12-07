plugins {
    alias(libs.plugins.cubentia.jvm.core)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.kotest.property)
}

// MethodSolveCorpusTest (30,903 solves) and ShippedContentTest (cross-module :app source scan) run in their own
// Test tasks below so :app-only PRs hit the Gradle build cache for :core:domain:test and Kover does not
// instrument the 30,903-solve corpus.
tasks.test {
    filter {
        excludeTestsMatching("dev.cubentia.domain.method.MethodSolveCorpusTest")
        excludeTestsMatching("dev.cubentia.domain.content.ShippedContentTest")
    }
    // Run independent test classes concurrently (methods within a class stay sequential).
    systemProperty("junit.jupiter.execution.parallel.enabled", "true")
    systemProperty("junit.jupiter.execution.parallel.mode.default", "same_thread")
    systemProperty("junit.jupiter.execution.parallel.mode.classes.default", "concurrent")
    // Story 10.34: the golden state-replay test reads the checked-in continuous sessions.
    inputs
        .dir(rootProject.layout.projectDirectory.dir("Fixtures/continuous"))
        .optional()
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("continuousSessions")
    // Free-order face scan: FreeFaceParityTest replays the device recordings kept as evidence.
    inputs
        .dir(rootProject.layout.projectDirectory.dir("docs/evidence/quick-scan-2026-12"))
        .optional()
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("quickScanEvidenceSessions")
    // GH #498: the parser side of the debug timing line, shared with :app's producer test.
    inputs
        .file(rootProject.layout.projectDirectory.file("Fixtures/diagnostics/quick-scan-timing-run-lines.txt"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("quickScanTimingLines")
}

// ShippedContentTest scans every Text(...) call in :app and :core:* main sources, and the :app strings.xml files,
// by file path, so those sources must be test inputs; isolating it keeps :app edits from invalidating :core:domain:test.
val shippedContentTest =
    tasks.register<Test>("shippedContentTest") {
        group = "verification"
        description = "Verifies shipped content bundles and Text(...) keys across :app and :core:*."
        testClassesDirs =
            sourceSets.test
                .get()
                .output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        useJUnitPlatform()
        filter {
            includeTestsMatching("dev.cubentia.domain.content.ShippedContentTest")
        }
        val repo = rootProject.layout.projectDirectory
        inputs
            .files(
                repo.dir("app/src/main/kotlin").asFileTree.matching { include("**/*.kt") },
                repo.dir("core").asFileTree.matching { include("*/src/main/kotlin/**/*.kt") },
                repo.dir("app/src/main/res").asFileTree.matching { include("values*/strings.xml") },
            ).withPathSensitivity(PathSensitivity.RELATIVE)
            .withPropertyName("textScanSources")
    }

// Story 15.1/15.2 FR-15 corpus: runs without Kover instrumentation, with the 3 methods in parallel, and without
// cross-module :app inputs so :app-only PRs hit the Gradle build cache.
val methodSolveCorpusTest =
    tasks.register<Test>("methodSolveCorpusTest") {
        group = "verification"
        description = "Runs the FR-15 method-solve corpus without Kover instrumentation."
        testClassesDirs =
            sourceSets.test
                .get()
                .output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        useJUnitPlatform()
        filter {
            includeTestsMatching("dev.cubentia.domain.method.MethodSolveCorpusTest")
        }
        systemProperty("junit.jupiter.execution.parallel.enabled", "true")
        systemProperty("junit.jupiter.execution.parallel.mode.default", "concurrent")
        shouldRunAfter(tasks.test)
    }
kover {
    currentProject {
        instrumentation {
            disabledForTestTasks.add(methodSolveCorpusTest.name)
            disabledForTestTasks.add(shippedContentTest.name)
        }
    }
}
tasks.named("check") {
    dependsOn(shippedContentTest, methodSolveCorpusTest)
}

// Offline evaluation tooling never enters the shipped main jar or Kover denominator.
val evaluation: SourceSet by sourceSets.creating
// GH #497: the session directory readers; the app compiles the same directory into its debug test source sets.
kotlin.sourceSets.named(evaluation.name) { kotlin.srcDir("src/sessionFiles/kotlin") }
evaluation.compileClasspath += sourceSets.main.get().output + sourceSets.main.get().compileClasspath
evaluation.runtimeClasspath += sourceSets.main.get().output + sourceSets.main.get().runtimeClasspath
dependencies { testImplementation(evaluation.output) }
tasks.named("assemble") { dependsOn(evaluation.classesTaskName) }
tasks.register<JavaExec>("evaluateLiveBaseline") {
    group = "verification"
    description = "Scores recorded live fixtures and updates the live baseline section."
    classpath = evaluation.runtimeClasspath
    mainClass.set("dev.cubentia.domain.recognition.evaluation.LiveBaselineMainKt")
    args(rootProject.file("Fixtures/live").path, rootProject.file("docs/spikes/oq-4-guided-scan.md").path)
}

// Story 10.23: the per-sticker Kotlin reads (self, second, gated) of the sticker model's held-out groups. On demand only.
tasks.register<JavaExec>("exportKotlinStickerReads") {
    group = "verification"
    description = "Writes docs/evidence/10-23/kotlin-reads.json for tools/sticker-model/evaluate.py."
    classpath = evaluation.runtimeClasspath
    mainClass.set("dev.cubentia.domain.recognition.evaluation.sticker.KotlinStickerReadsMainKt")
    args(
        rootProject.file("tools/sticker-model/holdout.json").path,
        rootProject.file("Fixtures").path,
        rootProject.file("docs/evidence/10-23/kotlin-reads.json").path,
    )
}

// Story 10.1: the decision K pipeline (all-Kotlin reader, self-calibration, assembly) on the live fixtures. On demand only.
tasks.register<JavaExec>("evaluateScanAccuracy") {
    group = "verification"
    description = "Scores the Kotlin scan pipeline on the live fixtures and updates docs/scan-accuracy.md."
    classpath = evaluation.runtimeClasspath
    mainClass.set("dev.cubentia.domain.recognition.evaluation.scan.ScanAccuracyMainKt")
    args(rootProject.file("Fixtures/live").path, rootProject.file("docs/scan-accuracy.md").path)
}

// Story 10.13 (OQ-7): OpenCV runs only in this on-demand spike source set. Nothing wires it into assemble, build,
// check or test, so the ~110 MB JVM OpenCV jar is never downloaded or compiled by CI.
val recognitionSpike: SourceSet by sourceSets.creating
recognitionSpike.compileClasspath += evaluation.output + evaluation.compileClasspath
recognitionSpike.runtimeClasspath += evaluation.output + evaluation.runtimeClasspath
dependencies { "recognitionSpikeImplementation"(libs.opencv.openpnp) }
kover { currentProject { sources { excludedSourceSets.add(recognitionSpike.name) } } }

// The Android runtimes OQ-7 would ship, resolved only to measure their size (never put on a classpath).
val recognitionRuntimeAars: Configuration by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}
dependencies {
    recognitionRuntimeAars(variantOf(libs.opencv.android) { artifactType("aar") })
    recognitionRuntimeAars(variantOf(libs.litert) { artifactType("aar") })
}
tasks.register<JavaExec>("evaluateRecognitionApproaches") {
    group = "verification"
    description = "Compares the OQ-7 recognition approaches on the live fixtures and updates the OQ-7 spike results."
    classpath = recognitionSpike.runtimeClasspath
    mainClass.set("dev.cubentia.domain.recognition.evaluation.oq7.RecognitionApproachMainKt")
    val aars = recognitionRuntimeAars
    inputs.files(aars)
    argumentProviders.add {
        val files = aars.files.sortedBy { it.name }

        fun aar(prefix: String) = files.singleOrNull { it.name.startsWith(prefix) }?.path ?: error("Missing $prefix AAR in $files")
        listOf(
            rootProject.file("Fixtures/live").path,
            rootProject.file("docs/spikes/oq-7-recognition-approach.md").path,
            aar("opencv-"),
            aar("litert-"),
        )
    }
}

tasks.register<JavaExec>("evaluateQuickScan") {
    group = "verification"
    description = "Tallies device-session Quick Scan runs from a CubentiaScanDiag log."
    classpath = evaluation.runtimeClasspath
    mainClass.set("dev.cubentia.domain.recognition.evaluation.quickscan.QuickScanMeasurementKt")
    val report = layout.buildDirectory.file("reports/quick-scan-measurement.md")
    argumentProviders.add { listOf(report.get().asFile.absolutePath) }
}

// Story 10.34: state replay of recorded continuous Quick Scan sessions (AD-9 Frames). On demand only, never in check.
// Args: [root] [--session <dir>] [--report <file>] [--refresh-golden]; default root Fixtures/continuous.
tasks.register<JavaExec>("replayContinuousSession") {
    group = "verification"
    description = "Replays recorded continuous Quick Scan sessions through a fresh mapper and reports snapshot/cue diffs."
    classpath = evaluation.runtimeClasspath
    mainClass.set("dev.cubentia.domain.recognition.evaluation.continuous.ContinuousSessionReplayMainKt")
    workingDir = rootDir
    args("Fixtures/continuous")
}

// Free-order face scan spike, step 2: replays recorded sessions through the Kotlin FreeFaceScan. On demand only.
// Args: OUT.jsonl REPO_ROOT SESSION_ROOT... ; compare with tools/quick-scan-freeface-spike/compare_golden.py.
tasks.register<JavaExec>("replayFreeFace") {
    group = "verification"
    description = "Replays recorded continuous sessions through the free-order face scan and writes its decodes."
    classpath = evaluation.runtimeClasspath
    mainClass.set("dev.cubentia.domain.recognition.evaluation.freeface.FreeFaceReplayMainKt")
    workingDir = rootDir
}

// Story 10.41: scores sessions recorded with the free-order reader against their written scramble and the mapper on the
// same frames; prints the per-device pass line. On demand only. Args: ROOT TRUTH.json (FreeOrderGate documents the file).
tasks.register<JavaExec>("scoreFreeOrderSessions") {
    group = "verification"
    description = "Scores recorded free-order sessions against a truth file and reports the pass line per device."
    classpath = evaluation.runtimeClasspath
    mainClass.set("dev.cubentia.domain.recognition.evaluation.freeface.FreeOrderGateMainKt")
    workingDir = rootDir
}

// Story 10.39: compares the Kotlin free-order face scan with the PC spike on simulated scans. On demand only, never in
// check (the 782 scans measured are 109 MB and stay outside the repository). Args: SCANS.jsonl, written by
// tools/quick-scan-freeface-spike/export_sim.py. The Lab entry and the accept rule are internal, hence the test classpath.
tasks.register<JavaExec>("compareFreeFaceSimulation") {
    group = "verification"
    description = "Replays exported simulated scans through the free-order face scan and reports every decode that differs."
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dev.cubentia.domain.recognition.freeface.FreeFaceSimulationKt")
    workingDir = rootDir
}

// GH #498: replays the committed real-phone sessions with each mapper deviation switched off. On demand only, never in check.
// The switches are internal to the main sources, so this runs on the test classpath.
tasks.register<JavaExec>("reportMapperDeviations") {
    group = "verification"
    description = "Replays recorded continuous sessions with each mapper deviation off and writes the comparison report."
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dev.cubentia.domain.recognition.evaluation.continuous.MapperDeviationReportMainKt")
    workingDir = rootDir
    args("docs/evidence/quick-scan-2026-12", "docs/evidence/gh-498/real-session-deviations.md")
}

// Story 10.34: regenerates the synthetic stand-in sessions under Fixtures/continuous from SyntheticCubeStream. On demand.
tasks.register<JavaExec>("generateSyntheticSessions") {
    group = "verification"
    description = "Writes Fixtures/continuous/synthetic-*-v1 from SyntheticCubeStream (honestly labelled synthetic)."
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dev.cubentia.domain.recognition.continuous.session.SyntheticSessionGeneratorKt")
    workingDir = rootDir
    args("Fixtures/continuous")
}

tasks.register<JavaExec>("evaluateMatrix") {
    group = "verification"
    description = "Scores recognition matrix runs and updates the OQ-8 report."
    classpath = evaluation.runtimeClasspath
    mainClass.set("dev.cubentia.domain.recognition.evaluation.matrix.MatrixMainKt")
    workingDir = rootDir
    args("Fixtures/matrix", "Fixtures/matrix/truth.csv", "docs/spikes/oq-8-recognition-matrix.md")
}
