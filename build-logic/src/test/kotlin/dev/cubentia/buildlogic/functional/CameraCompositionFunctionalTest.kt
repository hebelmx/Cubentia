package dev.cubentia.buildlogic.functional

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class CameraCompositionFunctionalTest {
    /** [AndroidFixture] writes `src/camera/AndroidManifest.xml` and the fake CameraX/LiteRT catalog modules. */
    private fun fixture(name: String) =
        AndroidFixture("camera-$name", plugins = listOf("cubentia.release", "cubentia.quality")).also {
            it.write("src/camera/continuous/assets/sticker_centers_v2_int8.tflite", "continuous-model-bytes")
            it.write("src/camera/corner/assets/corner_keypoints.tflite", "corner-model-bytes-legacy")
        }

    private fun mergedAssets(
        fixture: AndroidFixture,
        variant: String,
    ): List<String> =
        fixture.projectDir
            .resolve("build/intermediates/assets/$variant")
            .walkTopDown()
            .filter(File::isFile)
            .map { it.name }
            .toList()

    private fun append(
        fixture: AndroidFixture,
        script: String,
    ) = fixture.write(
        "build.gradle.kts",
        fixture.projectDir.resolve("build.gradle.kts").readText() + "\n" + script,
    )

    /**
     * The all-OFF fixture: release and benchmark with every camera flag OFF (the pre-0.11.0 levels), plus [raised]
     * release-only levels (a Kotlin expression such as `+ ("CAMERA_SCAN" to "GA")`). Keeps OFF coverage now that the
     * real release raises camera flags (Story 10.11 run 1).
     */
    private fun cameraOffRelease(
        fixture: AndroidFixture,
        raised: String = "",
    ) = append(
        fixture,
        """
        cubentiaFeatureFlags {
            val cameraOff = byBuildType.getValue("release") + dev.cubentia.buildlogic.policy.FeatureFlagLevels.cameraFlags.associateWith { "OFF" }
            byBuildType = byBuildType + ("release" to (cameraOff $raised)) + ("benchmark" to cameraOff)
        }
        """.trimIndent(),
    )

    @Test
    fun `all-OFF release composes debug only`() {
        val f = fixture("today")
        cameraOffRelease(f)
        f.build(
            "checkDebugMergedManifest",
            "checkDebugCameraClasspath",
            "checkReleaseMergedManifest",
            "checkBenchmarkMergedManifest",
            "checkReleaseCameraClasspath",
            "checkBenchmarkCameraClasspath",
            "writePrivacyFacts",
        )
        listOf("debug", "release", "benchmark").forEach { variant ->
            val manifest =
                f.projectDir
                    .resolve(
                        "build/intermediates/merged_manifest/$variant/" +
                            "process${variant.replaceFirstChar { it.uppercase() }}MainManifest/AndroidManifest.xml",
                    ).readText()
            assertTrue(("android.permission.CAMERA" in manifest) == (variant == "debug"), manifest)
            assertTrue(("DEBUG_CAMERA_MARKER" in manifest) == (variant == "debug"), manifest)
            assertTrue(("android.hardware.camera" in manifest) == (variant == "debug"), manifest)
        }
        val debug = f.build("dependencies", "--configuration", "debugRuntimeClasspath").output
        assertTrue("androidx.camera:camera-camera2:1.0" in debug, debug)
        assertTrue("com.google.ai.edge.litert:litert:1.0" in debug, debug)
        val release = f.build("dependencies", "--configuration", "releaseRuntimeClasspath").output
        assertTrue("androidx.camera:" !in release, release)
        assertTrue("com.google.ai.edge.litert:" !in release, release)
        f.build("checkDebugElfAlignment", "checkReleaseElfAlignment")
        val facts = f.projectDir.resolve("docs/privacy-facts.json").readText()
        assertTrue("\"schemaVersion\": 1," in facts && "cameraFramesLeaveDevice" !in facts, facts)
    }

    @Test
    fun `the real release composes Guided camera and continuous Quick Scan without corner_keypoints`() {
        val f = fixture("release-0-11-0")
        // The app's own camera manifest, so its uses-feature declarations are checked as merged.
        f.write("src/camera/AndroidManifest.xml", File("../app/src/camera/AndroidManifest.xml").readText())
        f.build(
            "mergeReleaseAssets",
            "mergeBenchmarkAssets",
            "checkReleaseMergedManifest",
            "checkReleaseCameraClasspath",
            "checkBenchmarkCameraClasspath",
            "writePrivacyFacts",
            "generateReleaseBuildConfig",
        )
        val manifest =
            f.projectDir
                .resolve("build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml")
                .readText()
        assertTrue("android.permission.CAMERA" in manifest && "android.permission.INTERNET" !in manifest, manifest)
        // CAMERA alone would make Play require a camera and autofocus; scanning is optional.
        listOf("android.hardware.camera.any", "android.hardware.camera", "android.hardware.camera.autofocus").forEach { feature ->
            assertTrue(
                Regex("""<uses-feature\s+android:name="${Regex.escape(feature)}"\s+android:required="false"\s*/>""")
                    .containsMatchIn(manifest),
                "$feature not optional: $manifest",
            )
        }
        val buildConfig =
            f.projectDir
                .resolve("build/generated/source/buildConfig/release")
                .walkTopDown()
                .single { it.name == "BuildConfig.java" }
                .readText()
        assertTrue(
            "QUICK_SCAN=BETA,PLACEMENT=BETA,CASE_RECOGNITION=GA,TEST_ME=BETA,CAMERA_SCAN=GA,ADAPTIVE_ASSISTANCE=GA" in buildConfig,
            buildConfig,
        )
        assertTrue("DEBUG_CAMERA_MARKER" !in manifest && "FOREGROUND_SERVICE" !in manifest, manifest)
        val assets = mergedAssets(f, "release")
        assertTrue("sticker_centers_v2_int8.tflite" in assets, assets.toString())
        assertFalse("corner_keypoints.tflite" in assets, assets.toString())
        val benchmark = mergedAssets(f, "benchmark")
        assertFalse("corner_keypoints.tflite" in benchmark, benchmark.toString())
        val facts = f.projectDir.resolve("docs/privacy-facts.json").readText()
        assertTrue("\"schemaVersion\": 2," in facts && "\"cameraFramesLeaveDevice\": false," in facts, facts)
    }

    @Test
    fun `debuggable camera OFF has no debug camera tools`() {
        val f = fixture("debug-off")
        append(
            f,
            """
            cubentiaFeatureFlags {
                byBuildType = byBuildType + ("debug" to (byBuildType.getValue("release") + dev.cubentia.buildlogic.policy.FeatureFlagLevels.cameraFlags.associateWith { "OFF" }))
            }
            """.trimIndent(),
        )
        f.build("checkDebugMergedManifest", "checkDebugCameraClasspath")
        val manifest =
            f.projectDir
                .resolve(
                    "build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml",
                ).readText()
        assertTrue("DEBUG_CAMERA_MARKER" !in manifest && "android.permission.CAMERA" !in manifest, manifest)
    }

    @Test
    fun `OFF rejects stray permission and camera dependency`() {
        val f = fixture("stray")
        cameraOffRelease(f)
        f.write(
            "src/release/AndroidManifest.xml",
            """<manifest xmlns:android="http://schemas.android.com/apk/res/android">
<uses-permission android:name="android.permission.CAMERA"/>
</manifest>""",
        )
        assertTrue("android.permission.CAMERA" in f.buildAndFail("checkReleaseMergedManifest").output)
        append(f, """dependencies { "releaseImplementation"("androidx.camera:camera-camera2:1.0") }""")
        assertTrue("androidx.camera:camera-camera2:1.0" in f.buildAndFail("checkReleaseCameraClasspath").output)
    }

    @Test
    fun `raised guided-only release composes camera without either tflite or LiteRT`() {
        val f = fixture("raised")
        cameraOffRelease(f, raised = """+ ("CAMERA_SCAN" to "GA")""")
        f.build("mergeReleaseAssets", "checkReleaseMergedManifest", "checkReleaseCameraClasspath", "writePrivacyFacts")
        val manifest =
            f.projectDir
                .resolve("build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml")
                .readText()
        assertTrue("android.permission.CAMERA" in manifest && "android.hardware.camera.any" in manifest, manifest)
        assertTrue("DEBUG_CAMERA_MARKER" !in manifest, manifest)
        val facts = f.projectDir.resolve("docs/privacy-facts.json").readText()
        assertTrue(Regex("\"runtimePermissions\":\\s*\\[\\s*\"android.permission.CAMERA\"\\s*]").containsMatchIn(facts), facts)
        assertTrue("\"schemaVersion\": 2," in facts && "\"cameraFramesLeaveDevice\": false," in facts, facts)
        val releaseDeps = f.build("dependencies", "--configuration", "releaseRuntimeClasspath").output
        assertTrue("androidx.camera:camera-camera2:1.0" in releaseDeps, releaseDeps)
        assertTrue("com.google.ai.edge.litert:" !in releaseDeps, releaseDeps)
        val assets = mergedAssets(f, "release")
        assertFalse("sticker_centers_v2_int8.tflite" in assets, assets.toString())
        assertFalse("corner_keypoints.tflite" in assets, assets.toString())
    }

    @Test
    fun `011 continuous-only profile ships sticker_centers without corner_keypoints and checks ELF alignment`() {
        val f = fixture("continuous-only")
        // Without -Pcubentia.release011=true, the release011 build type and its tasks are absent from default builds.
        val missing = f.buildAndFail("checkRelease011Size").output
        assertTrue("checkRelease011Size" in missing, missing)

        f.build(
            "-Pcubentia.release011=true",
            "mergeRelease011Assets",
            "checkRelease011MergedManifest",
            "checkRelease011CameraClasspath",
            "checkRelease011ShadowReader",
            "checkRelease011ElfAlignment",
        )
        val mergedManifest =
            f.projectDir
                .resolve("build/intermediates/merged_manifest/release011/processRelease011MainManifest/AndroidManifest.xml")
                .readText()
        assertFalse("FOREGROUND_SERVICE" in mergedManifest, mergedManifest)
        val deps = f.build("-Pcubentia.release011=true", "dependencies", "--configuration", "release011RuntimeClasspath").output
        assertTrue("com.google.ai.edge.litert:litert:1.0" in deps, deps)
        val assets = mergedAssets(f, "release011")
        assertTrue("sticker_centers_v2_int8.tflite" in assets, assets.toString())
        assertFalse("corner_keypoints.tflite" in assets, assets.toString())
        assertFalse(assets.any { it.startsWith("sticker_reader") }, assets.toString())

        // Replace LiteRT with a 4 KB aligned .so and verify checkRelease011ElfAlignment fails loudly.
        f.publishAar(
            "com.google.ai.edge.litert",
            "litert",
            entries =
                mapOf(
                    "jni/arm64-v8a/libLiteRt.so" to
                        dev.cubentia.buildlogic.policy.ElfAlignmentPolicyTest
                            .elf64(listOf(0x1000L)),
                ),
            manifestPermissions =
                listOf(
                    "android.permission.FOREGROUND_SERVICE",
                    "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
                ),
        )
        val fail = f.buildAndFail("-Pcubentia.release011=true", "checkRelease011ElfAlignment").output
        assertTrue("0x1000" in fail && "libLiteRt.so" in fail, fail)
    }

    @Test
    fun `CASE_RECOGNITION alone ships no model or LiteRT in release while debug keeps corner_keypoints`() {
        val f = fixture("case-only")
        cameraOffRelease(f, raised = """+ ("CAMERA_SCAN" to "BETA") + ("CASE_RECOGNITION" to "GA")""")
        f.build(
            "mergeReleaseAssets",
            "mergeDebugAssets",
            "checkReleaseMergedManifest",
            "checkReleaseCameraClasspath",
            "checkReleaseShadowReader",
            "checkDebugCameraClasspath",
        )
        val deps = f.build("dependencies", "--configuration", "releaseRuntimeClasspath").output
        assertTrue("androidx.camera:camera-camera2:1.0" in deps, deps)
        assertTrue("com.google.ai.edge.litert:" !in deps, deps)
        val assets = mergedAssets(f, "release")
        assertFalse("corner_keypoints.tflite" in assets, assets.toString())
        assertFalse("sticker_centers_v2_int8.tflite" in assets, assets.toString())
        val debug = mergedAssets(f, "debug")
        assertTrue("corner_keypoints.tflite" in debug, debug.toString())
    }

    @Test
    fun `cornerR8 composes both continuous and legacy corner models`() {
        val f = fixture("corner-r8")
        f.build(
            "-Pcubentia.cornerR8=true",
            "mergeCornerR8Assets",
            "checkCornerR8MergedManifest",
            "checkCornerR8CameraClasspath",
            "checkCornerR8ShadowReader",
        )
        val assets = mergedAssets(f, "cornerR8")
        assertTrue("sticker_centers_v2_int8.tflite" in assets, assets.toString())
        assertTrue("corner_keypoints.tflite" in assets, assets.toString())
    }

    @Test
    fun `checkCameraSize excludes corner assets and classes and avoids double-counting when release enables continuous`() {
        val f = fixture("camera-size-no-double-count")
        f.write("src/camera/assets/shared.bin", "12345")
        f.write("src/camera/kotlin/dev/cubentia/app/camera/SharedCam.kt", "package dev.cubentia.app.camera\nclass SharedCam\n")
        f.write(
            "src/camera/continuous/kotlin/dev/cubentia/app/camera/continuous/ContDet.kt",
            "package dev.cubentia.app.camera.continuous\nclass ContDet\n",
        )
        f.write(
            "src/camera/corner/kotlin/dev/cubentia/app/camera/corner/LegacyCorner.kt",
            "package dev.cubentia.app.camera.corner\nclass LegacyCorner\n",
        )
        append(
            f,
            """
            tasks.register("inspectCameraSize") {
                dependsOn("compileDebugKotlin")
                doLast {
                    val t = tasks.named("checkCameraSize", dev.cubentia.buildlogic.tasks.CheckCameraSizeTask::class.java).get()
                    val assets = t.cameraAssets.files.filter { it.isFile }.map { it.name }.sorted()
                    val classes = t.cameraClasses.files.filter { it.isFile }.map { it.name }.sorted()
                    println("CAMERA_SIZE_ASSETS=" + assets.joinToString(","))
                    println("CAMERA_SIZE_CLASSES=" + classes.joinToString(","))
                }
            }
            """.trimIndent(),
        )
        cameraOffRelease(f)
        val offOut = f.build("inspectCameraSize").output
        assertTrue("CAMERA_SIZE_ASSETS=shared.bin,sticker_centers_v2_int8.tflite" in offOut, offOut)
        assertTrue("CAMERA_SIZE_CLASSES=ContDet.class,SharedCam.class" in offOut, offOut)
        assertFalse("LegacyCorner.class" in offOut, offOut)

        // Intermediate branch: release already ships Guided camera (CAMERA_SCAN=GA) while QUICK_SCAN=OFF.
        val baseBuild = f.projectDir.resolve("build.gradle.kts").readText()
        f.write(
            "build.gradle.kts",
            baseBuild +
                "\n" +
                """
                cubentiaFeatureFlags {
                    byBuildType = byBuildType + ("release" to (byBuildType.getValue("release") + ("CAMERA_SCAN" to "GA")))
                }
                """.trimIndent(),
        )
        val guidedOut = f.build("inspectCameraSize").output
        assertTrue("CAMERA_SIZE_ASSETS=sticker_centers_v2_int8.tflite" in guidedOut, guidedOut)
        assertFalse("shared.bin" in guidedOut, guidedOut)
        assertTrue("CAMERA_SIZE_CLASSES=ContDet.class" in guidedOut, guidedOut)
        assertFalse("SharedCam.class" in guidedOut, guidedOut)
        assertFalse("LegacyCorner.class" in guidedOut, guidedOut)

        // Final branch: release ships both Guided camera and continuous Quick Scan (zero double-counting).
        f.write(
            "build.gradle.kts",
            baseBuild +
                "\n" +
                """
                cubentiaFeatureFlags {
                    byBuildType = byBuildType + ("release" to (byBuildType.getValue("release") + ("CAMERA_SCAN" to "GA") + ("QUICK_SCAN" to "BETA")))
                }
                """.trimIndent(),
        )
        val onOut = f.build("inspectCameraSize").output
        assertTrue("CAMERA_SIZE_ASSETS=" in onOut && "sticker_centers_v2_int8.tflite" !in onOut && "shared.bin" !in onOut, onOut)
        assertEquals(true, "CAMERA_SIZE_CLASSES=\n" in onOut.replace("\r\n", "\n"), onOut)
    }

    @Test
    fun `dependent flags without CAMERA_SCAN fail configuration`() {
        listOf("PLACEMENT", "QUICK_SCAN", "CASE_RECOGNITION").forEach { flag ->
            val f = fixture("invalid-$flag")
            cameraOffRelease(f, raised = """+ ("$flag" to "BETA")""")
            val output = f.buildAndFail("help").output
            assertTrue(flag in output && "CAMERA_SCAN" in output, output)
        }
    }
}
