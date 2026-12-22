/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.DirectoryToolPort
import de.heckenmann.danny.agent.tools.api.ToolDirectoryEntry
import de.heckenmann.danny.agent.tools.api.ToolDirectoryGrant
import de.heckenmann.danny.agent.tools.api.ToolDirectoryMatch
import de.heckenmann.danny.agent.tools.api.ToolDirectoryMimeType
import de.heckenmann.danny.agent.tools.api.ToolTextWriteIntent
import de.heckenmann.danny.branding.APP_NAME
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Encodes opaque, explicitly granted directory access for [WorkspaceFileTool]. */
internal class WorkspaceGrantedDirectoryActions(
    private val directories: DirectoryToolPort,
) {
    fun rootsJson() =
        buildJsonObject {
            put(
                "roots",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", WORKSPACE_ROOT_ID)
                            put("displayName", "$APP_NAME workspace")
                            put("origin", "SERVER")
                            put("mode", "READ_WRITE")
                            put("available", true)
                        },
                    )
                    directories.listGrants().forEach { add(grantJson(it)) }
                },
            )
        }

    fun entriesJson(
        rootId: String,
        path: String,
    ) = entriesJson(directories.list(rootId, path))

    fun readText(
        rootId: String,
        path: String,
    ): String = directories.readText(rootId, path)

    fun mimeJson(
        rootId: String,
        path: String,
    ) = mimeJson(directories.detectMimeType(rootId, path))

    fun searchJson(
        rootId: String,
        query: String,
        path: String,
    ) = matchesJson(directories.search(rootId, query, path))

    fun globJson(
        rootId: String,
        path: String,
        pattern: String,
    ) = entriesJson(directories.glob(rootId, path, pattern))

    fun readEditableText(
        rootId: String,
        path: String,
    ) = directories.readEditableText(rootId, path)

    fun publishText(
        rootId: String,
        path: String,
        content: String,
        intent: ToolTextWriteIntent,
    ): String = directories.publishText(rootId, path, content, intent)

    fun writeText(
        rootId: String,
        path: String,
        content: String,
    ): String = directories.writeText(rootId, path, content)

    fun editText(
        rootId: String,
        path: String,
        oldText: String,
        newText: String,
    ): String = directories.editText(rootId, path, oldText, newText)

    fun createDirectory(
        rootId: String,
        path: String,
    ): String = directories.createDirectory(rootId, path)

    fun delete(
        rootId: String,
        path: String,
        recursive: Boolean,
    ) = directories.delete(rootId, path, recursive)

    fun copy(
        sourceRootId: String,
        sourcePath: String,
        targetRootId: String,
        targetPath: String,
    ): String = directories.copy(sourceRootId, sourcePath, targetRootId, targetPath)

    fun move(
        sourceRootId: String,
        sourcePath: String,
        targetRootId: String,
        targetPath: String,
    ): String = directories.move(sourceRootId, sourcePath, targetRootId, targetPath)

    private fun grantJson(grant: ToolDirectoryGrant) =
        buildJsonObject {
            put("id", grant.id)
            put("displayName", grant.displayName)
            put("origin", grant.origin)
            put("mode", grant.mode)
            put("available", grant.available)
        }

    private fun entriesJson(entries: List<ToolDirectoryEntry>) =
        buildJsonObject {
            put(
                "entries",
                buildJsonArray {
                    entries.forEach { entry ->
                        add(
                            buildJsonObject {
                                put("path", entry.path)
                                put("directory", entry.directory)
                                entry.sizeBytes?.let { put("sizeBytes", it) }
                            },
                        )
                    }
                },
            )
        }

    private fun matchesJson(matches: List<ToolDirectoryMatch>) =
        buildJsonObject {
            put(
                "matches",
                buildJsonArray {
                    matches.forEach { match ->
                        add(
                            buildJsonObject {
                                put("path", match.path)
                                put("line", match.line)
                                put("snippet", match.snippet)
                            },
                        )
                    }
                },
            )
        }

    private fun mimeJson(mime: ToolDirectoryMimeType) =
        buildJsonObject {
            put("detectedMimeType", mime.detectedMimeType)
            put("inspectedBytes", mime.inspectedBytes)
        }

    companion object {
        const val WORKSPACE_ROOT_ID = "workspace"
    }
}
