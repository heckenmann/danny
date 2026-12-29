/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.AgentManager
import de.heckenmann.danny.agent.ChatRequestContext
import de.heckenmann.danny.agent.LLMProvider
import de.heckenmann.danny.agent.Message
import de.heckenmann.danny.agent.ModelSelection
import de.heckenmann.danny.agent.tools.api.ToolDownloadRequest
import de.heckenmann.danny.agent.tools.api.ToolEditableText
import de.heckenmann.danny.agent.tools.api.ToolExtractedText
import de.heckenmann.danny.agent.tools.api.ToolFileAnalysis
import de.heckenmann.danny.agent.tools.api.ToolImageAnalysis
import de.heckenmann.danny.agent.tools.api.ToolImageBytes
import de.heckenmann.danny.agent.tools.api.ToolImageInfo
import de.heckenmann.danny.agent.tools.api.ToolMimeType
import de.heckenmann.danny.agent.tools.api.ToolPdfAttachmentListing
import de.heckenmann.danny.agent.tools.api.ToolTextWriteIntent
import de.heckenmann.danny.agent.tools.api.ToolWindowState
import de.heckenmann.danny.agent.tools.api.ToolWorkspaceDirectoryDeletion
import de.heckenmann.danny.agent.tools.api.ToolWorkspaceEditorMetadata
import de.heckenmann.danny.agent.tools.api.ToolWorkspaceFile
import de.heckenmann.danny.agent.tools.api.ToolWorkspaceMatch
import de.heckenmann.danny.agent.tools.api.ToolWorkspaceSearch
import de.heckenmann.danny.agent.tools.api.ToolWorkspaceSync
import de.heckenmann.danny.agent.tools.api.ToolWorkspaceTextMatch
import de.heckenmann.danny.agent.tools.api.WorkspaceFileToolPort
import de.heckenmann.danny.agent.tools.api.WorkspaceLayoutToolPort
import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.protocol.TextFileWriteIntent
import de.heckenmann.danny.workspace.WorkspaceDownloadRequest
import de.heckenmann.danny.workspace.WorkspaceDownloadService
import de.heckenmann.danny.workspace.WorkspaceFileService
import de.heckenmann.danny.workspace.WorkspaceTextEditorService
import de.heckenmann.danny.workspace.globFiles
import de.heckenmann.danny.workspace.grepText
import de.heckenmann.danny.workspace.layout.WorkspaceLayoutService
import de.heckenmann.danny.workspace.layout.WorkspaceWindowState
import de.heckenmann.danny.workspace.pdf.WorkspacePdfAttachmentToolOperations
import de.heckenmann.danny.workspace.rangeSource
import de.heckenmann.danny.workspace.readCompleteBytes
import de.heckenmann.danny.workspace.readEditableText
import de.heckenmann.danny.workspace.replaceText
import de.heckenmann.danny.workspace.searchFiles
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.springframework.ai.content.Media
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Lazy
import org.springframework.core.io.ByteArrayResource
import org.springframework.stereotype.Component
import org.springframework.util.MimeType
import reactor.core.publisher.Mono
import reactor.core.scheduler.Schedulers
import java.util.Base64

/** Application adapter for managed workspace-file operations consumed by tools. */
@Component
class WorkspaceFileToolPortAdapter(
    private val files: WorkspaceFileService,
    private val llmProvider: ObjectProvider<LLMProvider>,
    private val downloads: WorkspaceDownloadService? = null,
    @param:Lazy private val agents: AgentManager? = null,
    private val textEditor: WorkspaceTextEditorService = WorkspaceTextEditorService(files),
    private val pdfAttachments: WorkspacePdfAttachmentToolOperations? = null,
) : WorkspaceFileToolPort {
    private val managedImages = ProviderManagedImageAnalysis(llmProvider, agents)

    override fun list(): List<ToolWorkspaceFile> = files.listFiles().map(::toToolFile)

    override fun listDirectories(): List<String> = files.listDirectories().map { it.replace('\\', '/') }

    override fun createDirectory(
        parentDirectory: String,
        name: String,
    ): String = files.createDirectory(parentDirectory, name)

    override fun search(
        query: String,
        mimeType: String?,
        path: String,
    ): ToolWorkspaceSearch =
        files.searchFiles(query, mimeType, path).let { result ->
            ToolWorkspaceSearch(
                result.query,
                result.matches.map {
                    ToolWorkspaceMatch(it.matchType, it.snippet, toToolFile(it.record))
                },
                result.incompleteMetadata,
            )
        }

    override fun glob(
        path: String,
        pattern: String,
    ): List<ToolWorkspaceFile> = files.globFiles(path, pattern).map(::toToolFile)

    override fun grep(
        query: String,
        path: String,
    ): List<ToolWorkspaceTextMatch> =
        files.grepText(query, path).map {
            ToolWorkspaceTextMatch(it.path.replace('\\', '/'), it.line, it.snippet)
        }

    override fun sync(): ToolWorkspaceSync =
        files.syncMetadataWithFilesystem().let { ToolWorkspaceSync(it.added, it.updated, it.removed, it.total) }

    override fun requireFile(
        id: String?,
        path: String?,
    ): ToolWorkspaceFile = toToolFile(files.requireFile(id, path))

    override fun delete(file: ToolWorkspaceFile): Boolean = files.deleteFile(file.id)

    override fun deleteDirectory(
        relativePath: String,
        recursive: Boolean,
    ): ToolWorkspaceDirectoryDeletion =
        files.deleteDirectory(relativePath, recursive).let {
            ToolWorkspaceDirectoryDeletion(it.relativePath, it.recursive, it.deletedFiles, it.deletedMetadata)
        }

    override fun hash(file: ToolWorkspaceFile): String = files.hash(files.requireFileWithoutContent(file.id, null))

    override fun readText(file: ToolWorkspaceFile): String = files.readText(files.requireFileWithoutContent(file.id, null))

    override fun listPdfAttachments(file: ToolWorkspaceFile): ToolPdfAttachmentListing = requirePdfAttachments().list(file.id)

    override fun importPdfAttachment(
        file: ToolWorkspaceFile,
        revision: String,
        index: Int,
    ): ToolWorkspaceFile = toToolFile(requirePdfAttachments().importSelected(file.id, revision, index))

    private fun requirePdfAttachments(): WorkspacePdfAttachmentToolOperations =
        checkNotNull(pdfAttachments) { "PDF attachment processing is unavailable" }

    override fun readEditableText(file: ToolWorkspaceFile): ToolEditableText =
        files.rangeSource(file.id).openFileRead().use {
            val snapshot = it.readEditableText(MAX_TOOL_EDITABLE_TEXT_BYTES)
            ToolEditableText(snapshot.text, snapshot.sha256)
        }

    override fun publishText(
        relativePath: String,
        content: String,
        intent: ToolTextWriteIntent,
    ): ToolWorkspaceFile =
        toToolFile(
            when (val precondition = intent.toProtocolIntent()) {
                TextFileWriteIntent.CreateOnly -> files.createText(relativePath, content, MAX_TOOL_EDITABLE_TEXT_BYTES)
                is TextFileWriteIntent.Replace ->
                    files.replaceTextAtRevision(relativePath, content, MAX_TOOL_EDITABLE_TEXT_BYTES, precondition)
            },
        )

    override fun writeText(
        relativePath: String,
        content: String,
    ): ToolWorkspaceFile = toToolFile(files.writeText(relativePath, content))

    override fun editText(
        path: String,
        oldText: String,
        newText: String,
    ): ToolWorkspaceFile = toToolFile(files.replaceText(path, oldText, newText))

    override fun copy(
        sourcePath: String,
        targetPath: String,
    ): ToolWorkspaceFile = toToolFile(files.copyFile(sourcePath, targetPath))

    override fun move(
        sourcePath: String,
        targetPath: String,
    ): ToolWorkspaceFile = toToolFile(files.moveFile(sourcePath, targetPath))

    override fun editorMetadata(file: ToolWorkspaceFile): ToolWorkspaceEditorMetadata =
        try {
            val snapshot = textEditor.read(file.id)
            ToolWorkspaceEditorMetadata(snapshot.format.name.lowercase(), snapshot.revision != null)
        } catch (failure: IllegalArgumentException) {
            if (failure.message?.startsWith("NOT_EDITABLE_TEXT:") != true) throw failure
            ToolWorkspaceEditorMetadata(null, false)
        }

    override fun extractPdfText(file: ToolWorkspaceFile): ToolExtractedText =
        files.extractPdfText(requireRecord(file)).let { ToolExtractedText(it.cached, it.text) }

    override fun renderPdfPage(
        file: ToolWorkspaceFile,
        page: Int,
    ): ToolWorkspaceFile = toToolFile(files.renderPdfPage(requireRecord(file), page))

    override fun imageInfo(file: ToolWorkspaceFile): ToolImageInfo =
        files.imageInfo(files.requireFileWithoutContent(file.id, null)).let {
            ToolImageInfo(it.mimeType, it.width, it.height, it.sizeBytes, it.sha256)
        }

    override fun imageBytes(file: ToolWorkspaceFile): ToolImageBytes =
        files.imageBytes(files.requireFileWithoutContent(file.id, null)).let { ToolImageBytes(it.mimeType, it.base64) }

    override fun requireFileWithoutContent(
        id: String?,
        path: String?,
    ): ToolWorkspaceFile = toToolFile(files.requireFileWithoutContent(id, path))

    override fun analyzeFileReactive(
        file: ToolWorkspaceFile,
        prompt: String,
        agentId: String?,
    ): Mono<ToolFileAnalysis> =
        Mono
            .fromCallable {
                val selection =
                    if (agentId == null) {
                        ModelSelection()
                    } else {
                        requireNotNull(
                            agents?.getSubAgent(agentId),
                        ) { "Expert is not available for file analysis" }.config.modelSelection()
                    }
                val bytes = files.rangeSource(file.id).openFileRead().use { it.readCompleteBytes(8 * 1024 * 1024L) }
                val media =
                    Media
                        .builder()
                        .mimeType(MimeType.valueOf(files.mimeDetector.detectNativeAnalysisMime(bytes)))
                        .data(ByteArrayResource(bytes))
                        .name(file.relativePath.substringAfterLast('/'))
                        .build()
                media to
                    ChatRequestContext(
                        messages = listOf(Message("user", prompt)),
                        provider = selection.provider,
                        model = selection.model,
                        variant = selection.variant,
                        parameters = selection.parameters,
                        options = selection.options,
                    )
            }.subscribeOn(Schedulers.boundedElastic())
            .flatMap { (media, request) -> llmProvider.getObject().fileReactive(media, request) }
            .map { ToolFileAnalysis(it.model, it.message.content) }

    override fun analyzeImage(
        file: ToolWorkspaceFile,
        prompt: String,
    ): ToolImageAnalysis = analyzeImage(file, prompt, null)

    override fun analyzeImageReactive(
        file: ToolWorkspaceFile,
        prompt: String,
    ): Mono<ToolImageAnalysis> = analyzeImageReactive(file, prompt, null)

    override fun analyzeImage(
        file: ToolWorkspaceFile,
        prompt: String,
        agentId: String?,
    ): ToolImageAnalysis =
        analyzeImageReactive(file, prompt, agentId).block()
            ?: error("Vision provider returned no response")

    override fun analyzeImageReactive(
        file: ToolWorkspaceFile,
        prompt: String,
        agentId: String?,
    ): Mono<ToolImageAnalysis> {
        val bytes = files.imageBytes(files.requireFileWithoutContent(file.id, null))
        return managedImages.analyze(Base64.getDecoder().decode(bytes.base64), prompt, agentId)
    }

    override fun detectMimeType(file: ToolWorkspaceFile): ToolMimeType =
        files.detectMimeType(requireRecord(file)).let { ToolMimeType(it.detectedMimeType, it.storedMimeType, it.sizeBytes, it.sha256) }

    override fun download(request: ToolDownloadRequest): ToolWorkspaceFile =
        requireNotNull(downloads) { "Workspace downloads are not configured" }
            .download(WorkspaceDownloadRequest(request.source, request.directory, request.filename))
            .let(::toToolFile)

    override fun download(
        request: ToolDownloadRequest,
        onProgress: (Long, Long?) -> Unit,
    ): ToolWorkspaceFile =
        requireNotNull(downloads) { "Workspace downloads are not configured" }
            .download(WorkspaceDownloadRequest(request.source, request.directory, request.filename), onProgress)
            .let(::toToolFile)

    private fun requireRecord(file: ToolWorkspaceFile): WorkspaceFileRecord = files.requireFile(file.id, null)

    override fun download(
        request: ToolDownloadRequest,
        onProgress: (Long, Long?) -> Unit,
        onPhase: (de.heckenmann.danny.agent.tools.api.ToolDownloadPhase) -> Unit,
    ): ToolWorkspaceFile =
        requireNotNull(downloads) { "Workspace downloads are not configured" }
            .download(
                WorkspaceDownloadRequest(request.source, request.directory, request.filename),
                onProgress,
                onStatus = {
                    onPhase(
                        de.heckenmann.danny.agent.tools.api.ToolDownloadPhase
                            .valueOf(it.name),
                    )
                },
            ).let(::toToolFile)
}

/** Application adapter for workspace layout operations consumed by tools. */
@Component
class WorkspaceLayoutToolPortAdapter(
    private val layout: WorkspaceLayoutService,
) : WorkspaceLayoutToolPort {
    override fun reportJson(): String = JSON.encodeToString(layout.report())

    override fun windows(): List<ToolWindowState> = layout.report().windows.map(::toToolWindow)

    override fun apply(windows: List<ToolWindowState>): String =
        JSON.encodeToString(layout.applyWindowStates(windows.map(::toApplicationWindow)))

    private companion object {
        val JSON =
            Json {
                encodeDefaults = true
                prettyPrint = true
            }
    }
}

private fun toToolFile(record: WorkspaceFileRecord) =
    ToolWorkspaceFile(
        record.id,
        record.relativePath.replace('\\', '/'),
        record.originalName,
        record.mimeType,
        record.sizeBytes,
        record.sha256,
        record.extractedText != null,
        record.importedAt,
        record.updatedAt,
    )

private fun toToolWindow(window: WorkspaceWindowState) = ToolWindowState(window.id, window.order, window.visible, window.preferredWidth)

private fun toApplicationWindow(window: ToolWindowState) =
    WorkspaceWindowState(window.id, window.order, window.visible, window.preferredWidth)
