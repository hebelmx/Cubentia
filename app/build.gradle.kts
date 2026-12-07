import java.time.Duration

plugins {
    alias(libs.plugins.cubentia.android.app)
    alias(libs.plugins.cubentia.quality)
    alias(libs.plugins.cubentia.release)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
    alias(libs.plugins.kotlin.serialization)
}

room3 { schemaDirectory("$projectDir/schemas") }

val pruningTableAssets = project(":core:solver").layout.buildDirectory.dir("generated/pruningTableAsset")
tasks.named("preBuild") { dependsOn(":core:solver:writePruningTableAsset") }

android {
    namespace = "dev.cubentia.app"

    defaultConfig {
        applicationId = "com.exxerpro.cubentia"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures {
        compose = true
    }

    sourceSets.getByName("test").kotlin.directories += "src/sharedTest/kotlin"
    sourceSets.getByName("androidTest").kotlin.directories += "src/sharedTest/kotlin"

    // Story 3.8 bundled delivery (AD-8, NFR-11): the provider-format pruning table file, generated at build
    // time by :core:solver:writePruningTableAsset, ships as assets/solver/pruning-v1.bin in every variant.
    sourceSets.getByName("main").assets.directories += pruningTableAssets.get().asFile.path

    // Story 3.8 device corpus runner: the same Story 3.3 corpus code as the JVM harness. Story 12.2 also
    // compiles it into the release-equivalent `benchmark` build type for the production corpus run;
    // `release` never gets it (its activity is declared only in the debug and benchmark manifests).
    listOf("debug", "benchmark").forEach { buildType ->
        sourceSets.getByName(buildType).kotlin.directories += "../core/solver/src/benchmarkShared/kotlin"
        sourceSets.getByName(buildType).kotlin.directories += "src/corpusRunner/kotlin"
    }

    // GH #497: the continuous session directory readers, kept out of the shipped :core:domain jar.
    listOf("testDebug", "androidTestDebug").forEach {
        sourceSets.getByName(it).kotlin.directories += "../core/domain/src/sessionFiles/kotlin"
        // GH #497: how the image replay decodes stored model inputs; test code shared by its JVM and device tests.
        sourceSets.getByName(it).kotlin.directories += "src/imageReplay/kotlin"
    }

    // Robolectric reads debug assets; Android unit-test source-set assets are not merged by AGP.
    sourceSets.getByName("debug").assets.directories += "schemas"
    sourceSets.getByName("androidTest").assets.directories += "schemas"

    // Robolectric Compose tests read the merged resources (fonts, strings, drawables).
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.sqlite.framework)
    implementation(libs.kotlinx.serialization.json)
    ksp(libs.androidx.room.compiler)
    testImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.androidx.room.testing)
    implementation(libs.kotlinx.coroutines.core)
    implementation(project(":core:application"))
    implementation(project(":core:solver"))
    implementation(project(":core:domain"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.window.core)
    implementation(libs.androidx.activity.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.compiler)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    // Compose UI test brings espresso-core 3.5.0, whose idling reflects on InputManager.getInstance, which
    // Android 17 (API 37) removed; 3.7.0 matches the runner/core train above (Story 12.2 on the S24 FE).
    androidTestImplementation(libs.androidx.test.espresso.core)
    // KeyFlowHarness rotates the display itself (UiDevice.setOrientation*): large screens on Android 13+
    // can ignore Activity.requestedOrientation (#119 item 1).
    androidTestImplementation(libs.androidx.test.uiautomator)

    // Compose UI tests on the JVM: Robolectric runs JUnit4 tests under JUnit Platform via vintage.
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testRuntimeOnly(libs.junit.vintage.engine)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// Epic 5 retro item 23: Robolectric reads android-all from a Gradle-resolved directory (robolectric.offline)
// instead of fetching it from Maven inside the test JVM, where a network blip failed every test. Gradle
// retries the download and setup-gradle caches it between CI runs; a missing jar fails Robolectric loudly.
val robolectricAndroidAll = configurations.dependencyScope("robolectricAndroidAll")
val robolectricAndroidAllJars =
    configurations.resolvable("robolectricAndroidAllJars") {
        extendsFrom(robolectricAndroidAll.get())
        isTransitive = false
    }
dependencies { add(robolectricAndroidAll.name, libs.robolectric.android.all.instrumented) }

val robolectricDependencyDir = layout.buildDirectory.dir("robolectric-android-all")
val syncRobolectricAndroidAll =
    tasks.register<Sync>("syncRobolectricAndroidAll") {
        from(robolectricAndroidAllJars)
        into(robolectricDependencyDir)
    }
tasks.withType<Test>().configureEach {
    // The jar is a tracked input (a new pin re-runs tests); its absolute path is not, so the build cache relocates.
    inputs
        .files(syncRobolectricAndroidAll)
        .withPropertyName("robolectricAndroidAll")
        .withPathSensitivity(PathSensitivity.NAME_ONLY)
    // Story 10.22: the settle replay reads still burst 1's exposure series by file path.
    inputs
        .dir(rootProject.layout.projectDirectory.dir("docs/evidence/quick-scan-2026-11-22/bursts"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("quickScanBursts")
    // GH #497: the engine wiring test feeds a checked-in synthetic session.
    inputs
        .dir(rootProject.layout.projectDirectory.dir("Fixtures/continuous/synthetic-complete-v1"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("syntheticContinuousSession")
    // GH #498: the producer side of the debug timing line, shared with :core:domain's parser test.
    inputs
        .file(rootProject.layout.projectDirectory.file("Fixtures/diagnostics/quick-scan-timing-run-lines.txt"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("quickScanTimingLines")
    systemProperty("robolectric.offline", "true")
    // GH #497: opt-in random delays in the scan route tests (ScanScheduleFuzz); without the property nothing is delayed.
    providers.gradleProperty("cubentia.scheduleFuzzMs").orNull?.let { systemProperty("cubentia.scheduleFuzzMs", it) }
    // Story 10.40: the debug build's reader override, so BuildConfigFeatureFlagsTest expects what the build was given.
    providers.gradleProperty("quickScanReader").orNull?.let { systemProperty("cubentia.quickScanReader", it) }
    // 1,600+ Robolectric + Compose UI tests exhaust Gradle's 512m default heap and enter GC/looper hangs on CI.
    maxHeapSize = "1536m"
    forkEvery = 100
    systemProperty("junit.jupiter.execution.timeout.default", "2m")
    timeout.set(Duration.ofMinutes(15))
    val dependencyDir = robolectricDependencyDir.get().asFile.absolutePath
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Drobolectric.dependency.dir=$dependencyDir") })
}

// OQ-3 spike (Story 1.8), throwaway: compiled only with -Pcubentia.spike3d=true. Without the
// property nothing below adds a source, manifest entry or task to the default build. OpenGL ES only:
// the SceneView prototype was removed in Story 1.11 once reference-device timing confirmed OpenGL ES.
if (providers.gradleProperty("cubentia.spike3d").orNull == "true") {
    android {
        sourceSets.getByName("main").kotlin.directories += "src/spike3d/kotlin"
        sourceSets.getByName("test").kotlin.directories += "src/spike3dTest/kotlin"
        // The debug/release source sets have no manifest of their own, so the overlay merges into both.
        sourceSets.getByName("debug").manifest.srcFile("src/spike3d/AndroidManifest.xml")
        sourceSets.getByName("release").manifest.srcFile("src/spike3d/AndroidManifest.xml")
    }
}
