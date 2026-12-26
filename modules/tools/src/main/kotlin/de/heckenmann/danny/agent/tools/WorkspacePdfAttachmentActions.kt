/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.ToolResult
import de.heckenmann.danny.agent.tools.api.ToolWorkspaceFile
import de.heckenmann.danny.agent.tools.api.WorkspaceFileToolPort
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Lists and imports attachments only from an explicitly identified managed PDF revision. */
internal class WorkspacePdfAttachmentActions(
    private val workspaceFiles: WorkspaceFileToolPort,
) {
    fun renderPage(
        file: ToolWorkspaceFile,
        page: Int,
    ): ToolResult = success("workspace:file", workspaceFileJson(workspaceFiles.renderPdfPage(file, page)).toString())

    fun list(input: JsonObject): JsonObject {
        val file = pdfAttachmentFile(input)
        val listing = workspaceFiles.listPdfAttachments(file)
        val result =
            buildJsonObject {
                put("id", file.id)
                put("revision", listing.revision)
                put(
                    "attachments",
                    buildJsonArray {
                        listing.entries.forEach { entry ->
                            add(
                                buildJsonObject {
                                    put("index", entry.index)
                                    put("displayName", entry.displayName)
                                    put("canRead", entry.canRead)
                                },
                            )
                        }
                    },
                )
            }
        return result
    }

    fun importSelected(input: JsonObject): JsonObject {
        val revision = input.requiredString("attachmentRevision")
        require(revision.matches(Regex("[0-9a-f]{64}"))) { "Use the revision from listPdfAttachments" }
        val index = requireNotNull(input.int("attachmentIndex")) { "An attachment index is required" }
        require(index in 0..127) { "Invalid PDF attachment index" }
        val record = workspaceFiles.importPdfAttachment(pdfAttachmentFile(input), revision, index)
        return workspaceFileJson(record)
    }

    private fun pdfAttachmentFile(input: JsonObject): ToolWorkspaceFile {
        require(input.string("path") == null && input.string("rootId") in setOf(null, "workspace")) {
            "PDF attachment operations require a managed workspace file ID"
        }
        return workspaceFiles.requireFile(input.requiredString("id"), null)
    }
}
