/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.DirectoryToolPort
import de.heckenmann.danny.agent.tools.api.ToolDirectoryAttributes
import de.heckenmann.danny.agent.tools.api.ToolResult
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Explicit grant-only attribute actions with model-safe, categorized failures. */
internal class WorkspaceGrantedAttributeActions(
    private val directories: DirectoryToolPort,
) {
    /** Runs a stat, opt-in listing, or single-file permission/owner change. */
    fun execute(
        action: String,
        input: JsonObject,
    ): ToolResult =
        runCatching {
            val rootId = input.string("rootId").orEmpty()
            require(rootId.isNotBlank() && rootId != WorkspaceGrantedDirectoryActions.WORKSPACE_ROOT_ID) {
                "INVALID_ROOT: explicit directory grant required"
            }
            val path = input.string("path").orEmpty()
            val result =
                when (action) {
                    "list" ->
                        buildJsonObject {
                            put("entries", buildJsonArray { directories.listAttributes(rootId, path).forEach { add(entryJson(it)) } })
                        }
                    "stat" -> entryJson(directories.stat(rootId, path))
                    "setPermissions" ->
                        entryJson(
                            directories.setPermissions(rootId, path, requiredStringValue(input, "mode")),
                            updated = true,
                        )
                    "setOwner" -> entryJson(directories.setOwner(rootId, path, requiredStringValue(input, "owner")), updated = true)
                    else -> error("INVALID_ACTION: unsupported directory attribute action")
                }
            ToolResult(TOOL_ID, true, result.toString(), data = result)
        }.getOrElse(::failureResult)

    private fun requiredStringValue(
        input: JsonObject,
        name: String,
    ): String {
        val value = input[name] as? JsonPrimitive
        require(value?.isString == true) {
            if (name == "mode") "INVALID_MODE: supply an octal string" else "INVALID_PRINCIPAL: supply a user name string"
        }
        return value.content
    }

    private fun entryJson(
        entry: ToolDirectoryAttributes,
        updated: Boolean = false,
    ) = buildJsonObject {
        requireSafeResultPath(entry.path)
        if (updated) put("status", "updated")
        put("path", entry.path)
        put("directory", entry.directory)
        entry.sizeBytes?.let { put("sizeBytes", it) }
        entry.owner?.let { put("owner", it) }
        entry.group?.let { put("group", it) }
        entry.mode?.let { put("mode", it) }
        entry.permissions?.let { put("permissions", it) }
        put("ownerSupported", entry.ownerSupported)
        put("posixPermissionsSupported", entry.posixPermissionsSupported)
    }

    private fun requireSafeResultPath(path: String) {
        require(
            !path.startsWith('/') &&
                '\\' !in path &&
                !Regex("^[A-Za-z]:").containsMatchIn(path) &&
                path.split('/').none { it == ".." || it == "." } &&
                path.none { it.isISOControl() },
        ) { "MALFORMED_RESULT: filesystem owner returned an invalid relative path" }
    }

    private fun failureResult(error: Throwable): ToolResult {
        val detail = safeError(error)
        val category = detail.substringBefore(':')
        val normalizedCode =
            when {
                category.startsWith("INVALID_") -> "INVALID_ARGUMENT"
                category == "ACCESS_DENIED" -> "PERMISSION_DENIED"
                category == "MALFORMED_RESULT" -> "MALFORMED_RESULT"
                category == "NOT_FOUND" || category == "UNKNOWN_PRINCIPAL" -> "NOT_FOUND"
                category == "UNSUPPORTED" || category == "CLIENT_DISCONNECTED" -> "UNAVAILABLE"
                else -> "EXECUTION_FAILED"
            }
        return ToolResult(
            toolId = TOOL_ID,
            success = false,
            content = "",
            error = "$normalizedCode: $detail",
            data = buildJsonObject { put("category", category) },
        )
    }

    private fun safeError(failure: Throwable): String {
        val message = failure.message.orEmpty()
        return when (failureCategory(message)) {
            "INVALID_ROOT" -> "INVALID_ROOT: select an explicit directory grant from listRoots"
            "INVALID_PATH", "Path contains control characters" -> "INVALID_PATH: provide a valid grant-relative path"
            "INVALID_MODE" -> "INVALID_MODE: supply a four-character octal string from 0000 to 0777"
            "INVALID_PRINCIPAL" -> "INVALID_PRINCIPAL: provide a valid filesystem user name"
            "UNKNOWN_PRINCIPAL" -> "UNKNOWN_PRINCIPAL: the filesystem could not resolve the requested user"
            "UNSUPPORTED" -> "UNSUPPORTED: the filesystem does not support this attribute or a safe no-follow mutation"
            "ACCESS_DENIED" -> "ACCESS_DENIED: grant or filesystem does not permit this operation (including revoked grants)"
            "CLIENT_DISCONNECTED" -> "CLIENT_DISCONNECTED: the directory owner is unavailable"
            "NOT_FOUND" -> "NOT_FOUND: the directory entry no longer exists"
            "MALFORMED_RESULT" -> "MALFORMED_RESULT: filesystem owner returned an invalid relative path"
            else -> "IO_ERROR: the filesystem attribute operation failed"
        }
    }

    private fun failureCategory(message: String): String =
        when (message) {
            "Unknown or revoked directory grant", "Granted directory is unavailable" -> "ACCESS_DENIED"
            else -> message.substringBefore(':')
        }

    private companion object {
        const val TOOL_ID = "workspace:file"
    }
}
