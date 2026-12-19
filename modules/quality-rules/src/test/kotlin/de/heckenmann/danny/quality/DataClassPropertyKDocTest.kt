/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.quality

import dev.detekt.api.Config
import dev.detekt.test.lint
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Exercises the property documentation rule through Detekt's Kotlin parser. */
class DataClassPropertyKDocTest {
    @Test
    fun `accepts named constructor tags and direct comments`() {
        val code =
            """
            /**
             * Options sent for a request.
             * @property limit Maximum accepted entries.
             */
            data class Options(
                val limit: Int,
                /** Whether to retry on failure. */
                private val retry: Boolean,
            ) {
                /** Number of attempts so far. */
                var attempts: Int = 0
            }
            """.trimIndent()

        assertTrue(DataClassPropertyKDoc(Config.empty).lint(code).isEmpty())
    }

    @Test
    fun `reports distinct blank missing and mismatched field documentation`() {
        val code =
            """
            /**
             * A summary is not a property description.
             * @property limit
             * @property spelledWrong A mismatched name.
             */
            data class Options(val limit: Int, private val enabled: Boolean) {
                /** */
                val count: Int = 2
            }
            """.trimIndent()

        val names = DataClassPropertyKDoc(Config.empty).lint(code).map { it.message.substringAfter("'").substringBefore("'") }
        assertEquals(listOf("limit", "enabled", "count"), names)
    }

    @Test
    fun `does not inspect ordinary classes or inherited fields`() {
        val code =
            """
            interface Parent { val enabled: Boolean get() = true }
            class Ordinary(val name: String)
            /** @property name A consumer-facing name. */
            data class Options(val name: String) : Parent
            """.trimIndent()

        assertTrue(DataClassPropertyKDoc(Config.empty).lint(code).isEmpty())
    }
}
