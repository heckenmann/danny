/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.javascript

import de.heckenmann.danny.agent.tools.ToolEventBus
import de.heckenmann.danny.agent.tools.ToolRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Keeps Java host access disabled in the packaged constrained sandbox. */
class JavaScriptHostAccessTest {
    @Test
    fun `host builtins and class lookup remain unavailable`() {
        GraalJavaScriptExecutionService(
            { ToolRegistry(emptyList(), ToolEventBus()) },
            JavaScriptWorkspaceWriter { _, _ -> error("Unused") },
        ).use { service ->
            fun execute(source: String) = service.execute(JavaScriptExecutionRequest(source, enabledTools = emptySet()))

            assertEquals("undefined", execute("return typeof Java;").value)
            listOf(
                "return Java.type('java.lang.System').getProperties();",
                "return Java.type('java.lang.Thread').currentThread();",
                "return Java.type('java.lang.Runtime').getRuntime();",
            ).forEach { source ->
                assertFailsWith<JavaScriptExecutionException> { execute(source) }
            }
        }
    }
}
