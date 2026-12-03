package dev.cubentia.buildlogic.functional

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Story 7.8 (AD-15): the real `cubentia.release` plugin signs release only from a complete set of
 * `cubentia.signing.*` properties, and sets `versionCode`/`versionName` from `cubentia.version*`.
 */
class ReleaseSigningFunctionalTest {
    private fun fixture(name: String): AndroidFixture =
        AndroidFixture(name, plugins = listOf("cubentia.quality", "cubentia.release")).apply {
            projectDir.resolve("build.gradle.kts").appendText(
                """

                tasks.register("printReleaseSigning") {
                    val signing = android.buildTypes.getByName("release").signingConfig
                    val described = signing?.let { it.name + " " + it.storeType + " " + it.keyAlias } ?: "none"
                    doLast { println("SIGNING=" + described) }
                }

                // Declared inputs only: nothing is resolved.
                tasks.register("printReleaseComposition") {
                    val assets = android.sourceSets.getByName("release").assets.directories.joinToString()
                    val declared = configurations.getByName("releaseImplementation").dependencies.joinToString { it.name }
                    doLast {
                        println("ASSETS=" + assets)
                        println("DEPENDENCIES=" + declared)
                    }
                }
                """.trimIndent(),
            )
        }

    private fun AndroidFixture.mergedReleaseManifest(): String =
        projectDir
            .resolve("build/intermediates/merged_manifests/release")
            .walkTopDown()
            .first { it.name == "AndroidManifest.xml" }
            .readText()

    private val signingProps =
        listOf(
            "-Pcubentia.signing.storeFile=upload.p12",
            "-Pcubentia.signing.storePassword=pw",
            "-Pcubentia.signing.keyAlias=upload",
            "-Pcubentia.signing.keyPassword=pw",
        )

    @Test
    fun `without signing properties release stays unsigned`() {
        val output = fixture("release-unsigned").build("printReleaseSigning").output
        assertTrue(output.contains("SIGNING=none"), output)
    }

    @Test
    fun `complete signing and version properties sign release and set its version`() {
        val fixture = fixture("release-signed")
        val args = signingProps + listOf("-Pcubentia.versionCode=42", "-Pcubentia.versionName=1.2.3")
        val output = fixture.build("printReleaseSigning", "processReleaseManifest", *args.toTypedArray()).output
        assertTrue(output.contains("SIGNING=upload pkcs12 upload"), output)
        val manifest = fixture.mergedReleaseManifest()
        assertTrue(manifest.contains("android:versionCode=\"42\""), manifest)
        assertTrue(manifest.contains("android:versionName=\"1.2.3\""), manifest)
    }

    /** GH #500: the release unit-test opt-in adds a test activity to release, so it never meets upload signing. */
    @Test
    fun `release unit tests exist only when opted in and are refused with upload signing`() {
        val optIn = "-Pcubentia.releaseUnitTests=true"
        val plain = fixture("release-unit-tests-off").buildAndFail("testReleaseUnitTest", "--dry-run").output
        assertTrue(plain.contains("'testReleaseUnitTest' not found"), plain)

        val enabled = fixture("release-unit-tests-on").build("testReleaseUnitTest", "--dry-run", optIn).output
        assertTrue(enabled.contains(":testReleaseUnitTest SKIPPED"), enabled)

        val signed =
            fixture("release-unit-tests-signed").buildAndFail("printReleaseSigning", optIn, *signingProps.toTypedArray()).output
        assertTrue(signed.contains("cannot be combined with upload signing"), signed)
    }

    @Test
    fun `the Room schemas and the test activity join release only when release unit tests are opted in`() {
        fun composition(
            name: String,
            vararg args: String,
        ): Pair<String, String> {
            val lines = fixture(name).build("printReleaseComposition", *args).output.lines()
            return lines.single { it.startsWith("ASSETS=") } to lines.single { it.startsWith("DEPENDENCIES=") }
        }

        val (plainAssets, plainDependencies) = composition("release-composition-off")
        assertTrue("schemas" !in plainAssets, plainAssets)
        assertTrue("ui-test-manifest" !in plainDependencies, plainDependencies)

        val (assets, dependencies) = composition("release-composition-on", "-Pcubentia.releaseUnitTests=true")
        assertTrue("schemas" in assets, assets)
        assertTrue("ui-test-manifest" in dependencies, dependencies)
    }

    @Test
    fun `a partial signing set or a bad version fails configuration`() {
        val partial = fixture("release-partial").buildAndFail("printReleaseSigning", *signingProps.take(2).toTypedArray()).output
        assertTrue(partial.contains("missing: cubentia.signing.keyAlias, cubentia.signing.keyPassword"), partial)
        assertTrue(!partial.contains("=pw"), partial)

        val badCode = fixture("release-bad-code").buildAndFail("printReleaseSigning", "-Pcubentia.versionCode=0").output
        assertTrue(badCode.contains("cubentia.versionCode must be a positive integer"), badCode)
    }
}
