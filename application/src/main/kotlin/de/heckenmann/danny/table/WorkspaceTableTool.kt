/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.agent.tools.AgentTool
import de.heckenmann.danny.agent.tools.DannyTool
import de.heckenmann.danny.agent.tools.api.AnnotatedToolInput
import de.heckenmann.danny.agent.tools.api.ToolDefinition
import de.heckenmann.danny.agent.tools.api.ToolId
import de.heckenmann.danny.agent.tools.api.ToolInputAdditionalProperties
import de.heckenmann.danny.agent.tools.api.ToolInputContract
import de.heckenmann.danny.agent.tools.api.ToolInputField
import de.heckenmann.danny.agent.tools.api.ToolResult
import de.heckenmann.danny.agent.tools.failure
import de.heckenmann.danny.agent.tools.int
import de.heckenmann.danny.agent.tools.requiredString
import de.heckenmann.danny.agent.tools.string
import de.heckenmann.danny.agent.tools.success
import de.heckenmann.danny.agent.tools.toFunctionName
import de.heckenmann.danny.error.WorkspaceFileException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.IOException

/**
 * Lets enabled agents create and read managed workspace tables.
 *
 * Use cases: UC-0000165.
 */
@AgentTool
internal class WorkspaceTableTool(
    private val tables: WorkspaceTableService,
) : DannyTool {
    override val definition =
        ToolDefinition(
            id = ToolId(TOOL_ID),
            name = ToolId(TOOL_ID).toFunctionName(),
            description = "Create, list, read, edit cells and table shape, delete, and export structured tables in the managed workspace.",
            input = AnnotatedToolInput(WorkspaceTableToolInput::class.java),
        )

    override fun execute(
        inputJson: String,
        context: Map<String, Any>,
    ): ToolResult =
        runCatching {
            require(inputJson.length <= TableDocumentCodec.MAX_BYTES) { "Table request exceeds its size limit." }
            val input = Json.parseToJsonElement(inputJson).jsonObject
            when (val action = input.string("action")) {
                "create" -> create(input)
                "list" -> list(input)
                "get" -> get(input)
                "export" -> export(input)
                "delete" -> delete(input)
                "update" -> update(input)
                "addRows", "removeRows", "addColumns", "removeColumns", "renameColumn" -> editShape(input, action)
                else -> failure(TOOL_ID, "Unsupported table action.")
            }
        }.getOrElse {
            if (it is StaleWorkspaceTableException || it.message?.startsWith("WRITE_CONFLICT:") == true) {
                failure(TOOL_ID, "WRITE_CONFLICT: get the current table and retry with its revision.")
            } else {
                failure(TOOL_ID, "Table request failed. Check the input fields, table ID, and size limits.")
            }
        }

    private fun create(input: JsonObject): ToolResult {
        val columns =
            input["columns"]
                ?.let { values ->
                    Json.decodeFromJsonElement<List<WorkspaceTableColumnInput>>(values).map { TableColumn(it.name, it.typeHint) }
                }.orEmpty()
        val rows =
            input["rows"]
                ?.let { values ->
                    Json.decodeFromJsonElement<List<WorkspaceTableRowInput>>(values).map(WorkspaceTableRowInput::cells)
                }.orEmpty()
        val record = tables.create(TableDocument(input.requiredString("name"), columns, rows))
        return success(TOOL_ID, buildJsonObject { put("id", record.id) }.toString())
    }

    private fun list(input: JsonObject): ToolResult {
        val offset = input.int("offset") ?: 0
        require(offset >= 0)
        val available = tables.list()
        val page = available.drop(offset).take(METADATA_PAGE_SIZE)
        return success(
            TOOL_ID,
            buildJsonObject {
                putJsonArray("tables") {
                    page.forEach { record ->
                        val current = readMetadata(record.id)
                        addJsonObject {
                            put("id", record.id)
                            put("fileName", record.relativePath.substringAfterLast('/'))
                            put("lastModified", (current?.record ?: record).updatedAt.toString())
                            if (current == null) {
                                put("unavailable", true)
                            } else {
                                put("name", current.document.name)
                                put("rowCount", current.document.rows.size)
                                put("columnCount", current.document.columns.size)
                            }
                        }
                    }
                }
                if (offset.toLong() + page.size < available.size) put("nextOffset", offset + page.size)
            }.toString(),
        )
    }

    /** Reads verified current metadata without returning any cell values or failing the rest of the page. */
    private fun readMetadata(id: String): WorkspaceTableSnapshot? =
        try {
            tables.snapshot(id)
        } catch (_: WorkspaceFileException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IOException) {
            null
        }

    private fun get(input: JsonObject): ToolResult {
        val id = input.requiredString("id")
        val offset = input.int("offset") ?: 0
        require(offset >= 0)
        val snapshot = tables.snapshot(id)
        val table = snapshot.document
        val page = table.rows.drop(offset).take(PAGE_SIZE)
        val byteBudget = TableDocumentCodec.MAX_BYTES / 8
        var size = 0
        val rows =
            page.takeWhile { row ->
                size += Json.encodeToString(row).encodeToByteArray().size
                size <= byteBudget
            }
        return success(
            TOOL_ID,
            buildJsonObject {
                put("id", id)
                put("revision", snapshot.revision)
                put("rowCount", table.rows.size)
                put("columnCount", table.columns.size)
                put("table", Json.parseToJsonElement(TableDocumentCodec.encode(table.copy(rows = rows)).decodeToString()))
                if (offset.toLong() + rows.size < table.rows.size) put("nextOffset", offset + rows.size)
            }.toString(),
        )
    }

    private fun update(input: JsonObject): ToolResult {
        val id = input.requiredString("id")
        val revision = input.requiredString("expectedRevision")
        val edits = Json.decodeFromJsonElement<List<WorkspaceTableCellInput>>(requireNotNull(input["edits"]))
        val updated = tables.update(id, revision, edits)
        return success(TOOL_ID, buildJsonObject { put("revision", updated) }.toString())
    }

    private fun editShape(
        input: JsonObject,
        action: String,
    ): ToolResult {
        val id = input.requiredString("id")
        val revision = input.requiredString("expectedRevision")
        val updated =
            tables.edit(id, revision) { table ->
                when (action) {
                    "addRows" ->
                        TableShapeEdits.addRows(
                            table,
                            Json
                                .decodeFromJsonElement<List<WorkspaceTableRowInput>>(requireNotNull(input["rows"]))
                                .map(WorkspaceTableRowInput::cells),
                        )
                    "addColumns" ->
                        TableShapeEdits.addColumns(
                            table,
                            Json
                                .decodeFromJsonElement<List<WorkspaceTableColumnInput>>(requireNotNull(input["columns"]))
                                .map { TableColumn(it.name, it.typeHint) },
                        )
                    "removeRows" -> TableShapeEdits.removeRows(table, indexes(input))
                    "removeColumns" -> TableShapeEdits.removeColumns(table, indexes(input))
                    "renameColumn" -> TableShapeEdits.renameColumn(table, requireNotNull(input.int("column")), input.requiredString("name"))
                    else -> error("Unsupported table shape action")
                }
            }
        return success(TOOL_ID, buildJsonObject { put("revision", updated) }.toString())
    }

    private fun indexes(input: JsonObject): List<Int> = Json.decodeFromJsonElement(requireNotNull(input["indexes"]))

    private fun delete(input: JsonObject): ToolResult {
        val id = input.requiredString("id")
        val revision = input.requiredString("expectedRevision")
        if (!tables.delete(id, revision)) throw StaleWorkspaceTableException()
        return success(TOOL_ID, buildJsonObject { put("deleted", true) }.toString())
    }

    private fun export(input: JsonObject): ToolResult =
        success(TOOL_ID, WorkspaceTableExport.render(tables.get(input.requiredString("id")), input.requiredString("format")))

    private companion object {
        const val TOOL_ID = "table"
        const val PAGE_SIZE = 50
        const val METADATA_PAGE_SIZE = 10
    }
}

@ToolInputContract(additionalProperties = ToolInputAdditionalProperties.DENY)
private class WorkspaceTableToolInput(
    @ToolInputField(
        choices = [
            "list", "create", "get", "update", "addRows", "removeRows", "addColumns", "removeColumns", "renameColumn", "export", "delete",
        ],
        required = true,
    )
    val action: String,
    @ToolInputField(description = "Display name for create or renameColumn, up to 160 characters.")
    val name: String?,
    @ToolInputField(description = "Ordered columns for create or addColumns.")
    val columns: List<WorkspaceTableColumnInput>?,
    @ToolInputField(description = "Rows for create or addRows. Each row has one cell per column.")
    val rows: List<WorkspaceTableRowInput>?,
    @ToolInputField(description = "Managed file ID for get, edits, export, or delete.")
    val id: String?,
    @ToolInputField(description = "Optional zero-based offset returned by the previous list or get.")
    val offset: Int?,
    @ToolInputField(description = "Plain-text output format for export.", choices = ["csv", "markdown"])
    val format: String?,
    @ToolInputField(description = "Required for edits and deletion. Use the current revision from get.")
    val expectedRevision: String?,
    @ToolInputField(description = "For update: up to 200 distinct zero-based cell replacements.")
    val edits: List<WorkspaceTableCellInput>?,
    @ToolInputField(description = "For removal: distinct zero-based indexes before this edit.")
    val indexes: List<Int>?,
    @ToolInputField(description = "For renameColumn: zero-based column index.")
    val column: Int?,
)
