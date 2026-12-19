/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.canvas

import de.heckenmann.danny.agent.tools.api.CanvasToolPort
import de.heckenmann.danny.agent.tools.api.ToolCanvasRegion
import de.heckenmann.danny.agent.tools.api.ToolResult
import de.heckenmann.danny.agent.tools.failure
import de.heckenmann.danny.model.ModelContinuationMedia
import de.heckenmann.danny.model.ModelContinuationMediaCollector
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Supplies a bounded, transient rendered preview to a vision-capable model continuation. */
internal object CanvasInspect {
    private val json = Json { ignoreUnknownKeys = true }

    fun inspect(
        canvas: CanvasToolPort,
        input: JsonObject,
        context: Map<String, Any>,
    ): ToolResult =
        runCatching {
            val region = input.region()
            val expectedRevision =
                input["revision"]?.let { value ->
                    value.jsonPrimitive.longOrNull ?: error("revision must be an integer returned by get")
                }
            val visionSupported = context[ModelContinuationMediaCollector.VISION_SUPPORTED_CONTEXT_KEY] == true
            if (!visionSupported) return textOnly(canvas, expectedRevision)

            val preview = canvas.inspectPreview(expectedRevision, region)
            val collector =
                context[ModelContinuationMediaCollector.CONTEXT_KEY] as? ModelContinuationMediaCollector
                    ?: return failure(CanvasToolConstants.TOOL_ID, "Vision preview continuation is unavailable for this request.")
            val crop = preview.region?.let { " for crop (${it.x}, ${it.y}, ${it.width}, ${it.height})" }.orEmpty()
            collector.add(
                ModelContinuationMedia(
                    preview.image.mimeType,
                    preview.image.bytes,
                    "Inspect the rendered canvas preview at revision ${preview.revision}$crop. Render scale is 1 pixel per canvas unit; render warnings: none. The following image is transient and is not a conversation attachment.",
                ),
            )
            ToolResult(
                CanvasToolConstants.TOOL_ID,
                true,
                buildJsonObject {
                    put("visionInputSupported", true)
                    put("previewAttachedToNextModelStep", true)
                    put("revision", preview.revision)
                    put("mimeType", preview.image.mimeType)
                    put("width", preview.image.width)
                    put("height", preview.image.height)
                    put("renderScale", 1.0)
                    put("renderWarnings", JsonArray(emptyList()))
                    preview.region?.let { region ->
                        put(
                            "region",
                            buildJsonObject {
                                put("x", region.x)
                                put("y", region.y)
                                put("width", region.width)
                                put("height", region.height)
                            },
                        )
                    }
                }.toString(),
            )
        }.getOrElse { error ->
            failure(CanvasToolConstants.TOOL_ID, error.message ?: "Canvas preview could not be rendered.")
        }

    private fun textOnly(
        canvas: CanvasToolPort,
        expectedRevision: Long?,
    ): ToolResult {
        val source = canvas.snapshot()
        require(source.length <= MAX_SNAPSHOT_CHARACTERS) {
            "Canvas geometry summary exceeds the ${MAX_SNAPSHOT_CHARACTERS}-character inspection limit. Use a smaller drawing or a vision-capable model."
        }
        val snapshot =
            json.parseToJsonElement(source) as? JsonObject
                ?: return failure(CanvasToolConstants.TOOL_ID, "Canvas snapshot is unavailable.")
        val revision =
            snapshot["revision"]?.jsonPrimitive?.longOrNull
                ?: return failure(CanvasToolConstants.TOOL_ID, "Canvas snapshot has no revision.")
        if (expectedRevision != null && expectedRevision != revision) {
            return failure(CanvasToolConstants.TOOL_ID, "Canvas revision changed; inspect the latest revision and retry.")
        }
        val allFigures = snapshot["figures"] as? JsonArray ?: JsonArray(emptyList())
        val figures =
            allFigures.take(MAX_SUMMARY_FIGURES).mapNotNull { figure ->
                val fields = figure as? JsonObject ?: return@mapNotNull null
                buildJsonObject {
                    SUMMARY_FIELDS.forEach { key -> fields[key]?.let { put(key, it) } }
                    fields["content"]?.let { content ->
                        val text = (content as? JsonPrimitive)?.content
                        if (text != null) put("content", text.take(MAX_LABEL_CHARACTERS))
                    }
                }
            }
        return ToolResult(
            CanvasToolConstants.TOOL_ID,
            true,
            buildJsonObject {
                put("visionInputSupported", false)
                put("previewAttachedToNextModelStep", false)
                put("reason", "The selected model does not have confirmed image-input support.")
                put("revision", revision)
                put("documentId", snapshot["documentId"] ?: JsonPrimitive(""))
                put("figureCount", allFigures.size)
                put("figures", JsonArray(figures))
                put("truncated", allFigures.size > figures.size)
            }.toString(),
        )
    }

    private fun JsonObject.region(): ToolCanvasRegion? {
        if ("region" !in this) return null
        val value = this["region"] as? JsonObject ?: error("region must be an object with x, y, width and height")

        fun coordinate(name: String): Double =
            value[name]?.jsonPrimitive?.content?.toDoubleOrNull()
                ?: error("Preview region requires numeric $name")
        return ToolCanvasRegion(coordinate("x"), coordinate("y"), coordinate("width"), coordinate("height"))
    }

    private val SUMMARY_FIELDS = listOf("id", "type", "name", "displayName", "x", "y", "width", "height", "rotation")
    private const val MAX_SUMMARY_FIGURES = 100
    private const val MAX_LABEL_CHARACTERS = 240
    private const val MAX_SNAPSHOT_CHARACTERS = 1_000_000
}
