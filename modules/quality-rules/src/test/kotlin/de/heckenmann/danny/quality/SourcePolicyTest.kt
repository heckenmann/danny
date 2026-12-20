/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.quality

import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Checks parity with the previous Gradle file-header and effective-line policy. */
class SourcePolicyTest {
    private val header =
        """
        /*
         * SPDX-FileCopyrightText: 2026 heckenmann
         * SPDX-License-Identifier: MIT
         * Repository: https://github.com/heckenmann/danny
         */
        """.trimIndent()

    @Test
    fun `counts 300 effective lines and rejects the 301st`() {
        val rule = SourcePolicy(TestConfig("policy" to "effective-lines"))
        val source = "$header\n\n// ignored\n" + (1..300).joinToString("\n") { "val line$it = 0" }

        assertTrue(rule.lint(source).isEmpty())
        val finding = rule.lint("$source\n/* open\n */ val extra = 1").single()
        assertTrue(finding.message.contains("301 effective Kotlin lines"))
    }

    @Test
    fun `accepts an exact header before annotations but not a misplaced header`() {
        val rule = SourcePolicy(TestConfig("policy" to "spdx-header"))

        assertTrue(rule.lint("$header\n@file:Suppress(\"unused\")\npackage fixture\n").isEmpty())
        assertEquals(
            1,
            rule
                .lint("package fixture\n$header\n")
                .single()
                .entity.location.source.line,
        )
    }

    @Test
    fun `reports missing fields and obsolete repository URLs at the exact lines`() {
        val rule = SourcePolicy(TestConfig("policy" to "spdx-header"))
        val noLicense = header.lineSequence().filterNot { "Identifier" in it }.joinToString("\n")
        val obsolete = header.replace("/danny", "/legacy-repository")
        assertEquals(
            3,
            rule
                .lint("$noLicense\npackage fixture")
                .single()
                .entity.location.source.line,
        )
        assertEquals(
            4,
            rule
                .lint("$obsolete\npackage fixture")
                .single()
                .entity.location.source.line,
        )
    }

    @Test
    fun `reports a duplicate after blank lines despite source suppressions`() {
        val rule = SourcePolicy(TestConfig("policy" to "spdx-header"))
        val finding = rule.lint("$header\n\n$header\n@file:Suppress(\"ForbiddenSuppress\")\npackage fixture").single()

        assertEquals(7, finding.entity.location.source.line)
        assertEquals("Duplicate SPDX header.", finding.message)
    }

    @Test
    fun `keeps the existing line-local Desktop gRPC boundary`() {
        val rule = SourcePolicy(TestConfig("policy" to "desktop-grpc"))
        val source =
            """
            package fixture
            class Direct : ApplicationPort by delegate
            val bean = context.getBean<ApplicationPort>()
            val other = context.getBean(ApplicationPort::class.java)
            val client: ApplicationPort = grpcClient()
            """.trimIndent()

        assertEquals(listOf(2, 3, 4), rule.lint(source).map { it.entity.location.source.line })
    }

    @Test
    fun `reports each inline version category and permits catalog aliases`() {
        val rule = SourcePolicy(TestConfig("policy" to "centralized-versions"))
        val source =
            """
            plugins { id("example") version "1.2.3" }
            dependencies { implementation("example:library:1.2.3") }
            version = "1.2.3"
            dependencies { implementation("example:another:1.2.3") }
            """.trimIndent()
        val catalog =
            """
            plugins { alias(libs.plugins.example) }
            dependencies { implementation(libs.example.library) }
            version = rootProject.version
            """.trimIndent()

        assertEquals(listOf(1, 2, 3), rule.lint(source).map { it.entity.location.source.line })
        assertTrue(rule.lint(catalog).isEmpty())
    }

    @Test
    fun `retains autonomous Reactor restrictions on suspend and blocking constructs`() {
        val sample =
            """
            package fixture
            import kotlinx.coroutines.runBlocking as blocking
            suspend fun load() = blocking { 42 }
            fun blockIt() = source.block()
            fun blockRequired() = source.blockRequired()
            fun valid() = source.map { it }
            """.trimIndent()
        val findings =
            ArchitectureImport(
                TestConfig(
                    "forbiddenImports" to listOf("kotlinx.coroutines.*"),
                    "sourceBoundary" to "autonomous-reactor",
                ),
            ).lint(sample)

        assertEquals(listOf(2, 3, 4, 5), findings.map { it.entity.location.source.line })
    }
}
