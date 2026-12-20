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

/** Verifies the production Detekt header-input selection on an independent directory without Git metadata. */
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
            import de.heckenmann.danny.gradle.handwrittenKotlinFiles
            buildscript { dependencies { classpath(files("$logic")) } }
            plugins { base }
            val verifyHeaders = tasks.register("verifyHeaderInputs") {
                doLast {
                    val root = layout.projectDirectory
                    val actual = root.handwrittenKotlinFiles().files
                        .map { it.relativeTo(root.asFile).invariantSeparatorsPath }.toSet()
                    val expected = setOf("app/src/TopLevel.kt", "gradle/branding/Annotated.kt", "legacy/src/build/Missing.kt")
                    check(actual == expected) { "Unexpected header inputs: " + actual }
                    println("Header input selection verified")
                }
            }
            tasks.named("check") { dependsOn(verifyHeaders) }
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
        write("legacy/src/build/Missing.kt", "package fixture\n")
        assertContains(runner().build().output, "Header input selection verified")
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
