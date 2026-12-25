/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.DirectoryToolPort
import de.heckenmann.danny.agent.tools.api.ManagedDirectoryScope
import de.heckenmann.danny.agent.tools.api.ToolDefinition
import de.heckenmann.danny.agent.tools.api.ToolId
import de.heckenmann.danny.agent.tools.api.ToolResult
import de.heckenmann.danny.agent.tools.api.ToolWorkspaceFile
import de.heckenmann.danny.agent.tools.api.WorkspaceFileToolPort
import de.heckenmann.danny.branding.APP_NAME
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import reactor.core.publisher.Mono

/**
 * Tool that lets sub-agents inspect, analyze, and manage files imported into the managed workspace.
 *
 * Use cases: UC-0000024, UC-0000025, UC-0000026, UC-0000027, UC-0000109.
 */
@AgentTool
class WorkspaceFileTool(
    private val workspaceFiles: WorkspaceFileToolPort,
    directories: DirectoryToolPort = UnsupportedDirectoryToolPort,
) : DannyTool {
    override val supportedActions = workspaceFileActions

    private val grantedDirectories = WorkspaceGrantedDirectoryActions(directories)
    private val attributeActions = WorkspaceGrantedAttributeActions(directories)
    private val pdfAttachments = WorkspacePdfAttachmentActions(workspaceFiles)
    private val mediaActions = WorkspaceFileToolMediaActions(workspaceFiles)
    private val mutations = WorkspaceFileToolMutationActions(workspaceFiles, grantedDirectories)
    private val metadataActions = WorkspaceFileToolMetadataActions(workspaceFiles, grantedDirectories)
    private val reactiveActions = WorkspaceFileToolReactiveActions(workspaceFiles, mediaActions)
    override val definition =
        ToolDefinition(
            id = ToolId(TOOL_ID),
            name = ToolId(TOOL_ID).toFunctionName(),
            description =
                "Manage workspace and granted files through $APP_NAME. Discover roots with listRoots; do not invent paths. " +
                    "This tool checks access; do not use terminal permission checks. Use skills for skill documents. " +
                    "analyzeFile sends content to the selected model.",
            help = workspaceFileToolHelp(),
            input = workspaceFileInput,
        )

    override fun executeReactive(
        inputJson: String,
        context: Map<String, Any>,
    ): Mono<ToolResult> = reactiveActions.execute(inputJson, context) ?: super<DannyTool>.executeReactive(inputJson, context)

    override fun execute(
        inputJson: String,
        context: Map<String, Any>,
    ): ToolResult {
        val input = parseObject(inputJson)
        return runCatching {
            when (input.string("action") ?: workspaceFileInput.default("action")) {
                "listRoots" -> success(TOOL_ID, grantedDirectories.rootsJson().toString())
                "list" -> listRequested(input)
                "stat", "setPermissions", "setOwner" -> attributeActions.execute(input.requiredString("action"), input)
                "createDirectory" -> mutations.createDirectory(input)
                "search" ->
                    search(
                        input.string("rootId"),
                        input.requiredString("query"),
                        input.string("path").orEmpty(),
                        input.string("entryType"),
                        input.string("mimeType"),
                    )
                "glob" -> glob(input.string("rootId"), input.string("path").orEmpty(), input.requiredString("pattern"))
                "grep" -> grep(input.string("rootId"), input.requiredString("query"), input.string("path").orEmpty())
                "writeText" -> mutations.writeText(input)
                "edit" -> mutations.edit(input)
                "copy" -> mutations.transfer(input, move = false)
                "move" -> mutations.transfer(input, move = true)
                "info" -> info(file(input))
                "open-in-editor" -> metadataActions.editorMetadata(input)
                "sync" -> metadataActions.sync()
                "delete" -> mutations.delete(input)
                "deleteDirectory" -> mutations.deleteDirectory(input)
                "hash" -> metadataActions.hash(boundedFile(input))
                "readText" -> readText(input)
                "mime" -> metadataActions.mime(input)
                "extractPdfText" -> metadataActions.extractPdfText(file(input))
                "listPdfAttachments" -> success(TOOL_ID, pdfAttachments.list(input).toString())
                "importPdfAttachment" -> success(TOOL_ID, pdfAttachments.importSelected(input).toString())
                "renderPdfPage" -> renderPdfPage(file(input), input.int("page") ?: workspaceFileInput.default("page").toInt())
                "imageInfo" -> imageInfo(boundedFile(input))
                "imageBytes" -> success(TOOL_ID, mediaActions.imageBytes(boundedFile(input)).toString())
                "analyzeFile" -> analyze(input, context, image = false)
                "analyzeImage" -> analyze(input, context, image = true)
                else -> failure(TOOL_ID, "Unsupported workspace file action")
            }
        }.getOrElse { error ->
            failure(TOOL_ID, error.message ?: error::class.simpleName.orEmpty())
        }
    }

    private fun analyze(
        input: kotlinx.serialization.json.JsonObject,
        context: Map<String, Any>,
        image: Boolean,
    ): ToolResult {
        val file = boundedFile(input)
        val prompt = input.requiredString("prompt")
        val agentId = context["agentId"] as? String
        val response =
            if (image) {
                mediaActions.analyzeImage(file, prompt, agentId)
            } else {
                requireNotNull(mediaActions.analyzeFileReactive(file, prompt, agentId).block())
            }
        return success(TOOL_ID, response.toString())
    }

    private fun listRequested(input: kotlinx.serialization.json.JsonObject): ToolResult =
        if (input.boolean("includeAttributes") == true) {
            attributeActions.execute("list", input)
        } else {
            list(input.string("rootId"), input.string("path").orEmpty())
        }

    private fun list(
        rootId: String?,
        path: String,
    ): ToolResult {
        if (rootId != null && rootId != WorkspaceGrantedDirectoryActions.WORKSPACE_ROOT_ID) {
            return success(TOOL_ID, grantedDirectories.entriesJson(rootId, path).toString())
        }
        if (rootId == WorkspaceGrantedDirectoryActions.WORKSPACE_ROOT_ID || path.isNotEmpty()) {
            return success(TOOL_ID, mediaActions.workspaceEntries(ManagedDirectoryScope.parse(path).path).toString())
        }
        return listWorkspace()
    }

    private fun listWorkspace(): ToolResult =
        success(
            TOOL_ID,
            buildJsonObject {
                put(
                    "files",
                    buildJsonArray {
                        workspaceFiles.list().forEach { add(workspaceFileJson(it)) }
                    },
                )
                put(
                    "directories",
                    buildJsonArray {
                        workspaceFiles.listDirectories().forEach { add(JsonPrimitive(it)) }
                    },
                )
            }.toString(),
        )

    private fun info(record: ToolWorkspaceFile): ToolResult = success(TOOL_ID, workspaceFileJson(record).toString())

    private fun search(
        rootId: String?,
        query: String,
        path: String,
        entryType: String?,
        mimeType: String?,
    ): ToolResult {
        require(entryType == null || entryType in setOf("file", "directory")) {
            "entryType must be file or directory"
        }
        require(entryType != "directory" || mimeType == null) {
            "mimeType cannot be combined with entryType directory"
        }
        if (rootId != null && rootId != WorkspaceGrantedDirectoryActions.WORKSPACE_ROOT_ID) {
            require(entryType == null || entryType == "file") { "entryType directory is not supported for granted-directory search" }
            require(mimeType == null) { "mimeType is not supported for granted-directory search" }
            return success(TOOL_ID, grantedDirectories.searchJson(rootId, query, path).toString())
        }
        val scope = ManagedDirectoryScope.parse(path)
        val result = workspaceFiles.search(query, mimeType, scope.path)
        val directories =
            workspaceFiles
                .listDirectories()
                .filter { scope.contains(it) && it.contains(query, ignoreCase = true) }
        return success(
            TOOL_ID,
            buildJsonObject {
                put("query", result.query)
                put("incompleteMetadata", result.incompleteMetadata)
                entryType?.let { put("entryType", it) }
                mimeType?.let { put("mimeType", it) }
                put(
                    "matches",
                    buildJsonArray {
                        if (entryType != "directory") {
                            result.matches.forEach { match ->
                                add(
                                    buildJsonObject {
                                        put("entryType", "file")
                                        put("matchType", match.matchType)
                                        put("snippet", match.snippet)
                                        put("file", workspaceFileJson(match.file))
                                    },
                                )
                            }
                        }
                        if (entryType != "file") {
                            directories.forEach { directory ->
                                add(
                                    buildJsonObject {
                                        put("entryType", "directory")
                                        put("path", directory)
                                    },
                                )
                            }
                        }
                    },
                )
            }.toString(),
        )
    }

    private fun glob(
        rootId: String?,
        path: String,
        pattern: String,
    ): ToolResult {
        if (rootId != null && rootId != WorkspaceGrantedDirectoryActions.WORKSPACE_ROOT_ID) {
            return success(TOOL_ID, grantedDirectories.globJson(rootId, path, pattern).toString())
        }
        return success(
            TOOL_ID,
            buildJsonObject {
                put(
                    "files",
                    buildJsonArray {
                        workspaceFiles.glob(path, pattern).forEach { add(workspaceFileJson(it)) }
                    },
                )
            }.toString(),
        )
    }

    private fun grep(
        rootId: String?,
        query: String,
        path: String,
    ): ToolResult {
        if (rootId != null && rootId != WorkspaceGrantedDirectoryActions.WORKSPACE_ROOT_ID) {
            return success(TOOL_ID, grantedDirectories.searchJson(rootId, query, path).toString())
        }
        return success(
            TOOL_ID,
            buildJsonObject {
                put(
                    "matches",
                    buildJsonArray {
                        workspaceFiles.grep(query, path).forEach { match ->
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
            }.toString(),
        )
    }

    private fun readText(input: kotlinx.serialization.json.JsonObject): ToolResult {
        val includeRevision = input.boolean("includeRevision") ?: false
        val rootId = input.string("rootId")
        if (rootId != null && rootId != WorkspaceGrantedDirectoryActions.WORKSPACE_ROOT_ID) {
            return success(
                TOOL_ID,
                buildJsonObject {
                    put("path", input.requiredString("path"))
                    val path = input.requiredString("path")
                    if (includeRevision) {
                        val snapshot = grantedDirectories.readEditableText(rootId, path)
                        put("content", snapshot.content)
                        put("revision", snapshot.revision)
                    } else {
                        put("content", grantedDirectories.readText(rootId, path))
                    }
                }.toString(),
            )
        }
        return readWorkspaceText(boundedFile(input), includeRevision)
    }

    private fun readWorkspaceText(
        record: ToolWorkspaceFile,
        includeRevision: Boolean,
    ): ToolResult =
        success(
            TOOL_ID,
            buildJsonObject {
                put("id", record.id)
                put("path", record.relativePath)
                if (includeRevision) {
                    val snapshot = workspaceFiles.readEditableText(record)
                    put("content", snapshot.content)
                    put("revision", snapshot.revision)
                } else {
                    put("content", workspaceFiles.readText(record))
                }
            }.toString(),
        )

    private fun renderPdfPage(
        record: ToolWorkspaceFile,
        page: Int,
    ): ToolResult = success(TOOL_ID, workspaceFileJson(workspaceFiles.renderPdfPage(record, page)).toString())

    private fun imageInfo(record: ToolWorkspaceFile): ToolResult = success(TOOL_ID, mediaActions.imageInfo(record).toString())

    private fun file(input: kotlinx.serialization.json.JsonObject): ToolWorkspaceFile =
        workspaceFiles.requireFile(input.string("id"), input.string("path"))

    private fun boundedFile(input: kotlinx.serialization.json.JsonObject): ToolWorkspaceFile =
        workspaceFiles.requireFileWithoutContent(input.string("id"), input.string("path"))

    private companion object {
        const val TOOL_ID = "workspace:file"
    }
}
