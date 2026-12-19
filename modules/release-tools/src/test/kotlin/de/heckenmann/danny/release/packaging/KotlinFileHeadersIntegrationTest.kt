/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.release.packaging

import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertFalse

/** Runs the production header gate on an independent directory, without Git change metadata. */
@Tag("release-integration")
class KotlinFileHeadersIntegrationTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `verifies all handwritten Kotlin sources but skips generated and vendor directories`() {
        val repository = Path.of(System.getProperty("release.tools.repository"))
        val logic = repository.resolve("buildSrc/build/libs/buildSrc.jar").toString().replace('\\', '/')
        write("settings.gradle.kts", "rootProject.name = \"kotlin-headers-fixture\"\n")
        write(
            "build.gradle.kts",
            """
            import de.heckenmann.danny.gradle.VerifyKotlinFileHeaders
            import de.heckenmann.danny.gradle.effectiveKotlinLoc
            buildscript { dependencies { classpath(files("$logic")) } }
            plugins { base }
            val verifyHeaders = tasks.register<VerifyKotlinFileHeaders>("verifyKotlinFileHeaders") {
                repositoryRoot.set(layout.projectDirectory)
            }
            val verifyLoc = tasks.register("verifyEffectiveLoc") {
                doLast {
                    val header = listOf("/*", " * License metadata", " */", "")
                    val code = List(300) { "val example = 1" }
                    check(effectiveKotlinLoc(header + code) == 300)
                    check(effectiveKotlinLoc(header + code + "/* open" + " */ val extra = 1") == 301)
                }
            }
            tasks.named("check") { dependsOn(verifyHeaders, verifyLoc) }
            """.trimIndent(),
        )
        write("app/src/TopLevel.kt", "$header\npackage fixture\nfun answer() = 42\n")
        write("gradle/branding/Annotated.kt", "$header\n@file:Suppress(\"unused\")\npackage fixture\n")
        write("modules/example/build/Generated.kt", "package fixture\n")
        write("build-logic/build/generated-sources/GeneratedAccessor.kt", "package fixture\n")
        write("module/src/generated/AlsoGenerated.kt", "package fixture\n")
        write("docs/third-party/Vendored.kt", "/* Original vendor notice */\n")
        write("module/vendor/Foreign.kt", "/* Original vendor notice */\n")
        write("module/src/Script.kts", "println(\"not a .kt source\")\n")
        runner().build()

        write("legacy/src/build/Missing.kt", "package fixture\n")
        write("module/src/MissingField.kt", header.lineSequence().filterNot { "Identifier" in it }.joinToString("\n"))
        write("module/src/OldUrl.kt", header.replace("/danny", "/visual-agent"))
        write("module/src/Misplaced.kt", "package fixture\n$header\n")
        write("module/src/Duplicate.kt", "$header\n$header\npackage fixture\n")

        val output = runner().buildAndFail().output
        assertContains(output, "legacy/src/build/Missing.kt: line 1")
        assertContains(output, "module/src/MissingField.kt: line 3")
        assertContains(output, "module/src/OldUrl.kt: line 4")
        assertContains(output, "module/src/Misplaced.kt: line 1")
        assertContains(output, "module/src/Duplicate.kt: duplicate SPDX header")
        listOf("Generated.kt", "AlsoGenerated.kt", "GeneratedAccessor.kt", "Vendored.kt", "Foreign.kt", "Script.kts").forEach {
            assertFalse(output.contains(it))
        }
    }

    private fun runner(): GradleRunner =
        GradleRunner
            .create()
            .withProjectDir(root.toFile())
            .withArguments("check", "--offline", "--stacktrace")

    private fun write(
        relative: String,
        content: String,
    ) {
        val path = root.resolve(relative)
        Files.createDirectories(path.parent)
        Files.writeString(path, content)
    }

    private val header =
        """
        /*
         * SPDX-FileCopyrightText: 2026 heckenmann
         * SPDX-License-Identifier: MIT
         * Repository: https://github.com/heckenmann/danny
         */
        """.trimIndent()
}
