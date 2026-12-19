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

/** Exercises the import rule without conflating it with the retained non-import checks. */
class ArchitectureImportTest {
    @Test
    fun `reports forbidden plain and aliased imports despite source suppressions`() {
        val code =
            """
            @file:Suppress("ForbiddenSuppress", "ForbiddenImport")
            package example

            import reactor.core.publisher.Mono
            import kotlinx.coroutines.reactor.awaitSingle as awaitResult
            import kotlinx.coroutines.flow.Flow
            """.trimIndent()
        val findings = importRule("reactor.*", "*.reactor.*").lint(code)

        assertEquals(listOf(4, 5), findings.map { it.entity.location.source.line })
    }

    @Test
    fun `reports backend and desktop UI imports only under the matching policy`() {
        val code =
            """
            package example

            import org.springframework.context.ApplicationContext
            import de.heckenmann.danny.agent.AgentManager
            import java.awt.Image
            import de.heckenmann.danny.protocol.ApplicationPort
            """.trimIndent()

        assertEquals(
            listOf(3, 4),
            importRule("org.springframework.*", "de.heckenmann.danny.agent.*").lint(code).map {
                it.entity.location.source.line
            },
        )
        assertEquals(listOf(3), importRule("org.springframework.*").lint(code).map { it.entity.location.source.line })
        assertEquals(listOf(5), importRule("java.awt.*").lint(code).map { it.entity.location.source.line })
    }

    @Test
    fun `leaves fully qualified uses to the separate source boundary check`() {
        val code =
            """
            package example

            fun example() = reactor.core.publisher.Mono.empty<String>()
            """.trimIndent()

        assertTrue(importRule("reactor.*").lint(code).isEmpty())
    }

    private fun importRule(vararg imports: String): ArchitectureImport =
        ArchitectureImport(TestConfig("forbiddenImports" to imports.toList()))
}
