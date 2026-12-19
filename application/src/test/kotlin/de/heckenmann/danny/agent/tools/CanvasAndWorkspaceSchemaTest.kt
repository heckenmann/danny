/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.canvas.CanvasTool
import io.mockk.mockk
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Covers provider-facing input shapes without needing a UI or filesystem. */
class CanvasAndWorkspaceSchemaTest {
    @Test
    fun `canvas schema advertises all existing actions and coordinate shapes`() {
        val tool = CanvasTool(mockk())
        val schema = schema(tool)
        val props = schema.getValue("properties").jsonObject
        val action = props.getValue("action").jsonObject
        assertEquals("get", action.getValue("default").jsonPrimitive.content)
        assertEquals(
            setOf(
                "get",
                "changesSince",
                "validateLayout",
                "clear",
                "undo",
                "redo",
                "exportPng",
                "applyEdit",
                "applyBatch",
                "setStyle",
                "getLayers",
                "moveLayers",
                "setLayerName",
                "bringToFront",
                "bringForward",
                "sendBackward",
                "sendToBack",
                "zoomIn",
                "zoomOut",
                "fitDrawing",
                "resetView",
                "showGrid",
                "hideGrid",
                "selectMode",
                "penMode",
                "panMode",
                "connectorMode",
                "panBy",
                "drawText",
                "updateText",
                "measureText",
                "drawRect",
                "drawLine",
                "editConnector",
                "drawStroke",
                "drawCircle",
                "importSvg",
                "insertImage",
                "select",
                "selectAt",
                "moveFigure",
                "resizeFigure",
                "deleteSelectedFigures",
                "saveDocument",
                "openDocument",
                "captureImage",
                "inspect",
                "createMindMap",
                "addMindMapChild",
                "addMindMapSibling",
                "updateMindMapNode",
                "removeMindMapNode",
                "reparentMindMapNode",
                "toggleMindMapCollapsed",
                "relayoutMindMap",
                "clearMindMaps",
            ),
            action
                .getValue("enum")
                .jsonArray
                .map { it.jsonPrimitive.content }
                .toSet(),
        )
        val point =
            props
                .getValue("points")
                .jsonObject
                .getValue("items")
                .jsonObject
        assertEquals(
            setOf("x", "y"),
            point
                .getValue("required")
                .jsonArray
                .map { it.jsonPrimitive.content }
                .toSet(),
        )
        assertEquals(
            "number",
            props
                .getValue("width")
                .jsonObject
                .getValue("type")
                .jsonPrimitive.content,
        )
        assertEquals(
            "string",
            props
                .getValue("svg")
                .jsonObject
                .getValue("type")
                .jsonPrimitive.content,
        )
        assertEquals(
            "object",
            props
                .getValue("batch")
                .jsonObject
                .getValue("type")
                .jsonPrimitive.content,
        )
        val query =
            props
                .getValue("query")
                .jsonObject
                .getValue("properties")
                .jsonObject
        assertTrue(
            query.keys.containsAll(
                setOf("detail", "fields", "ids", "types", "nameContains", "selectionOnly", "filterBounds", "order", "limit", "cursor"),
            ),
        )
        assertEquals(
            setOf("summary", "selected", "full"),
            query
                .getValue("detail")
                .jsonObject
                .getValue("enum")
                .jsonArray
                .map { it.jsonPrimitive.content }
                .toSet(),
        )
        assertEquals(
            setOf("compact"),
            props
                .getValue("resultMode")
                .jsonObject
                .getValue("enum")
                .jsonArray
                .map { it.jsonPrimitive.content }
                .toSet(),
        )
        assertTrue(schema["required"]?.jsonArray.orEmpty().none { it.jsonPrimitive.content == "action" })
    }

    @Test
    fun `workspace schema matches routing and preserves read and write parameter types`() {
        val tool = WorkspaceFileTool(mockk())
        val schema = schema(tool)
        val props = schema.getValue("properties").jsonObject
        val action = props.getValue("action").jsonObject
        assertEquals("list", action.getValue("default").jsonPrimitive.content)
        assertEquals(
            tool.supportedActions,
            action
                .getValue("enum")
                .jsonArray
                .map { it.jsonPrimitive.content }
                .toSet(),
        )
        assertEquals(
            "boolean",
            props
                .getValue("recursive")
                .jsonObject
                .getValue("type")
                .jsonPrimitive.content,
        )
        assertEquals(
            "false",
            props
                .getValue("recursive")
                .jsonObject
                .getValue("default")
                .jsonPrimitive.content,
        )
        assertEquals(
            "1",
            props
                .getValue("page")
                .jsonObject
                .getValue("default")
                .jsonPrimitive.content,
        )
        assertTrue(props.keys.containsAll(setOf("rootId", "sourceRootId", "targetRootId", "oldText", "newText", "prompt")))
        assertFalse(schema["required"]?.jsonArray.orEmpty().any { it.jsonPrimitive.content == "action" })
    }

    private fun schema(tool: DannyTool) =
        Json
            .parseToJsonElement(ToolRegistry(listOf(tool), ToolEventBus()).definition(tool).inputSchema)
            .jsonObject
            .also {
                assertEquals("object", it.getValue("type").jsonPrimitive.content)
                assertTrue(
                    it
                        .getValue("properties")
                        .jsonObject.keys
                        .containsAll(setOf("async", "timeoutSeconds")),
                )
            }
}
