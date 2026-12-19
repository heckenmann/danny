/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.CanvasToolPort
import de.heckenmann.danny.agent.tools.api.ToolCanvasImage
import de.heckenmann.danny.agent.tools.canvas.CanvasTool
import de.heckenmann.danny.canvas.withCanvasService
import de.heckenmann.danny.server.SpringCanvasPort
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import org.springframework.ai.tokenizer.JTokkitTokenCountEstimator
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasToolHelpTest {
    @Test
    fun `on demand canvas reference covers the schema and every example runs through the handler`() {
        val port = mockk<CanvasToolPort>(relaxed = true)
        val snapshot =
            """{"revision":12,"documentId":"doc-1","figures":[{"id":"figure-1","index":0,"type":"rectangle","x":10,"y":20,"width":30,"height":40,"content":""},{"id":"figure-2","index":1,"type":"rectangle","x":50,"y":20,"width":30,"height":40,"content":""}]}"""
        every { port.snapshot() } returns snapshot
        every { port.applyEdit(any()) } returns snapshot
        every { port.applyBatch(any()) } returns """{"snapshot":$snapshot,"resolvedLocalIds":{"card":"figure-3"}}"""
        every { port.captureImage(any()) } returns ToolCanvasImage("png", "image/png", byteArrayOf(1), 1, 1)
        every { port.saveCapture(any(), any(), any()) } returns "capture-1"
        val tool = CanvasTool(port)
        val nativeSchemaTokens =
            JTokkitTokenCountEstimator().estimate(tool.definition.description) +
                JTokkitTokenCountEstimator().estimate(tool.definition.inputSchema)
        val reference = requireNotNull(tool.definition.help)
        val schemaActions =
            Json
                .parseToJsonElement(tool.definition.inputSchema)
                .jsonObject
                .getValue("properties")
                .jsonObject
                .getValue("action")
                .jsonObject
                .getValue("enum")
                .jsonArray
                .map { it.jsonPrimitive.content }
                .toSet()

        schemaActions.forEach { action ->
            assertContains(reference, "`$action`", message = "Undocumented canvas action: $action")
            val dispatched = tool.execute("""{"action":"$action"}""")
            assertFalse(dispatched.error == "Unsupported canvas action", "Schema action has no handler: $action")
        }
        // Selective queries need a nested schema; keep the larger native definition explicitly bounded.
        assertTrue(nativeSchemaTokens <= 2_000, "Canvas description and schema use $nativeSchemaTokens estimated tokens.")
        assertContains(reference, "External entities, scripts, event handlers, external resource references")
        assertContains(reference, "filled paths retain their stroke only")

        val examples =
            Regex("```json\\s*\\n(.*?)\\n```", RegexOption.DOT_MATCHES_ALL)
                .findAll(reference)
                .flatMap { match -> match.groupValues[1].lineSequence() }
                .filter(String::isNotBlank)
                .toList()
        assertTrue(examples.isNotEmpty(), "The on-demand reference must contain runnable JSON examples.")
        examples.forEach { source ->
            val input = Json.parseToJsonElement(source).jsonObject
            val action = input["action"]?.jsonPrimitive?.content ?: "get"
            assertContains(schemaActions, action, "The example uses a stale action: $source")
            val result = tool.execute(source)
            assertTrue(result.success, "Example failed for $action: ${result.error}: $source")
        }
    }

    @Test
    fun `canvas help discovery exposes reference and schema when native schema is omitted`() {
        val canvas = CanvasTool(mockk(relaxed = true))
        val registry = ToolRegistry(listOf(canvas), ToolEventBus())
        val help = ToolHelpTool { registry }
        val context = mapOf("enabledTools" to setOf("canvas"))

        val list = help.execute("""{"action":"list"}""", context)
        val show = help.execute("""{"action":"show","name":"canvas"}""", context)
        val call = help.execute("""{"action":"call","name":"canvas","arguments":{"action":"get"}}""", context)

        assertTrue(list.success)
        assertContains(list.content, "canvas")
        assertTrue(show.success)
        assertContains(show.content, requireNotNull(canvas.definition.help).take(120))
        assertContains(show.content, "Input schema:")
        assertContains(show.content, "\"action\"")
        assertTrue(call.success)
    }

    @Test
    fun `documented SVG example imports through the shared canvas service`() =
        withCanvasService { service, workspace ->
            val tool = CanvasTool(CanvasToolPortAdapter(service, FakeConversationStore(), workspace, service.changeActorContext))
            val reference = requireNotNull(tool.definition.help)
            val svgExample =
                Regex("```json\\s*\\n(.*?)\\n```", RegexOption.DOT_MATCHES_ALL)
                    .findAll(reference)
                    .flatMap { it.groupValues[1].lineSequence() }
                    .map(Json::parseToJsonElement)
                    .first { (it as? kotlinx.serialization.json.JsonObject)?.get("action")?.jsonPrimitive?.content == "importSvg" }

            val result = tool.execute(svgExample.toString())
            val response = Json.parseToJsonElement(result.content).jsonObject
            val snapshot = response.getValue("snapshot").jsonObject

            assertTrue(result.success)
            assertEquals(2, snapshot.getValue("figures").jsonArray.size)
            assertTrue(response.getValue("warnings").jsonArray.isEmpty())
        }

    @Test
    fun `model can page user and model edits from the shared change feed`() =
        withCanvasService { service, workspace ->
            val tool = CanvasTool(CanvasToolPortAdapter(service, FakeConversationStore(), workspace, service.changeActorContext))
            val desktop = SpringCanvasPort(service)
            val first = desktop.drawRect(10.0, 20.0, 30.0, 40.0, "#ffffff", null)
            val draw = tool.execute("""{"action":"drawText","text":"Model label","x":50,"y":60}""")
            val page =
                tool.execute(
                    """{"action":"changesSince","documentId":"${first.documentId}","afterSequence":0,"limit":10}""",
                )
            val changes =
                Json
                    .parseToJsonElement(page.content)
                    .jsonObject
                    .getValue("changes")
                    .jsonArray
            val latest = desktop.snapshot().latestChange

            assertTrue(draw.success)
            assertTrue(page.success)
            assertEquals(2, changes.size)
            assertEquals(
                "USER",
                changes[0]
                    .jsonObject
                    .getValue("actor")
                    .jsonPrimitive.content,
            )
            assertEquals(
                "MODEL",
                changes[1]
                    .jsonObject
                    .getValue("actor")
                    .jsonPrimitive.content,
            )
            assertEquals(
                "drawText",
                changes[1]
                    .jsonObject
                    .getValue("operation")
                    .jsonPrimitive.content,
            )
            assertEquals("MODEL", latest?.actor?.name)
            assertFalse(page.content.contains("Model label"), "Change feed records must not retain drawing payloads.")
        }

    @Test
    fun `stale canvas edit requires fresh get and can be reapplied without touching other figures`() =
        withCanvasService { service, workspace ->
            val tool = CanvasTool(CanvasToolPortAdapter(service, FakeConversationStore(), workspace))
            val desktop = SpringCanvasPort(service)
            val first = desktop.drawRect(10.0, 20.0, 30.0, 40.0, "#ffffff", null).figures.single()
            val observed = Json.parseToJsonElement(tool.execute("""{"action":"get"}""").content).jsonObject
            val observedRevision = observed.getValue("revision").jsonPrimitive.content
            val documentId = observed.getValue("documentId").jsonPrimitive.content
            desktop.drawRect(50.0, 60.0, 30.0, 40.0, "#ffffff", null)

            val stale =
                tool.execute(
                    """{"action":"applyEdit","edit":{"revision":$observedRevision,"documentId":"$documentId","transforms":[{"figureId":"${first.id}","x":100,"y":110,"width":30,"height":40}]}}""",
                )

            assertFalse(stale.success)
            assertContains(stale.error.orEmpty(), "changed")
            val fresh = Json.parseToJsonElement(tool.execute("""{"action":"get"}""").content).jsonObject
            val retried =
                tool.execute(
                    """{"action":"applyEdit","edit":{"revision":${fresh.getValue(
                        "revision",
                    ).jsonPrimitive.content},"documentId":"$documentId","transforms":[{"figureId":"${first.id}","x":100,"y":110,"width":30,"height":40}]}}""",
                )
            val figures =
                Json
                    .parseToJsonElement(tool.execute("""{"action":"get"}""").content)
                    .jsonObject
                    .getValue("figures")
                    .jsonArray

            assertTrue(retried.success)
            assertEquals(
                100.0,
                figures[0]
                    .jsonObject
                    .getValue("x")
                    .jsonPrimitive.content
                    .toDouble(),
            )
            assertEquals(
                50.0,
                figures[1]
                    .jsonObject
                    .getValue("x")
                    .jsonPrimitive.content
                    .toDouble(),
            )
        }
}
