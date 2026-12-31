/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.CanvasPort
import de.heckenmann.danny.protocol.PdfViewerPort
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.agents.*
import de.heckenmann.danny.ui.application.*
import de.heckenmann.danny.ui.canvas.*
import de.heckenmann.danny.ui.components.*
import de.heckenmann.danny.ui.components.ButtonLabel
import de.heckenmann.danny.ui.components.ScrollableColumn
import de.heckenmann.danny.ui.conversation.*
import de.heckenmann.danny.ui.files.*
import de.heckenmann.danny.ui.files.pdf.ComposePdfPreview
import de.heckenmann.danny.ui.modal.*
import de.heckenmann.danny.ui.settings.*
import de.heckenmann.danny.ui.status.*
import de.heckenmann.danny.ui.todo.*
import de.heckenmann.danny.ui.workspace.*
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Workspace files panel for importing, searching, syncing, and deleting files.
 *
 * Use cases: UC-0000023, UC-0000024, UC-0000025, UC-0000026, UC-0000031,
 * UC-0000071, UC-0000160.
 *
 * @param workspaceFileService Workspace file import, sync, and metadata
 * @param canvasOperations Canvas document opener for `.canvas` files
 * @param modalRequester Modal requester used for confirmations and file previews
 * @param pdfViewer Desktop PDF renderer when supported by the current runtime
 */
@Composable
internal fun FilesPanel(
    workspaceFileService: WorkspaceFilePort,
    canvasOperations: CanvasPort,
    modalRequester: ComposeModalRequester,
    activityPort: ActivityPort,
    canvasWorkspace: CanvasWorkspace? = null,
    pdfViewer: PdfViewerPort? = null,
) {
    var files by remember { mutableStateOf(emptyList<WorkspaceFile>()) }
    var directories by remember { mutableStateOf(emptyList<String>()) }
    var locations by remember { mutableStateOf(WorkspaceLocationHistory()) }
    val currentDirectory = locations.current
    val openParent = { locations = locations.open(currentDirectory.substringBeforeLast('/', "")) }
    var sort by remember { mutableStateOf(WorkspaceBrowserSort()) }
    val query = locations.query
    val searchAllFolders = locations.recursive
    var metadataFilters by remember { mutableStateOf(WorkspaceMetadataFilters()) }
    var status by remember { mutableStateOf("Loading workspace…") }
    var refreshFailed by remember { mutableStateOf(false) }
    var refreshActive by remember { mutableStateOf(false) }
    var hasLoaded by remember { mutableStateOf(false) }
    var downloads by remember { mutableStateOf(emptyList<WorkspaceDownload>()) }
    val scope = rememberCoroutineScope()
    val refreshLock = remember { Mutex() }
    val canvasSession = canvasWorkspace?.session ?: rememberCanvasPanelSession(canvasOperations, activityPort)

    /** Refreshes workspace metadata and active download state off the UI thread. */
    suspend fun refreshWorkspace() =
        refreshLock.withLock {
            refreshActive = true
            try {
                val snapshot =
                    workspaceIo {
                        // Read transfers first: completed transfers disappear only after file metadata is registered.
                        val active = workspaceFileService.activeDownloads()
                        WorkspaceBrowserSnapshot(workspaceFileService.listFiles(), workspaceFileService.listDirectories(), active)
                    }.getOrElse {
                        refreshFailed = true
                        return@withLock
                    }
                files = snapshot.files
                directories = snapshot.directories
                downloads = snapshot.downloads
                refreshFailed = false
                hasLoaded = true
                if (status == "Loading workspace…") status = "Workspace ready"
            } finally {
                refreshActive = false
            }
        }

    /** Reads transfer progress without reloading files or folders for each progress hint. */
    suspend fun refreshDownloadProgress(): Boolean =
        refreshLock.withLock {
            val current = workspaceIo { workspaceFileService.activeDownloads() }.getOrElse { return@withLock true }
            val requiresReconciliation = downloads.any { previous -> current.none { it.id == previous.id } }
            if (!requiresReconciliation) downloads = current
            requiresReconciliation
        }

    val downloadControls = rememberDownloadControls(workspaceFileService, ::refreshWorkspace) { status = it }
    val refresh = rememberWorkspaceRefresh(workspaceFileService, ::refreshWorkspace, ::refreshDownloadProgress)
    val requestedArtifact = LocalWorkspaceArtifactPath.current?.value
    LaunchedEffect(requestedArtifact) {
        requestedArtifact?.let { path ->
            locations = locations.open(path.replace('\\', '/').substringBeforeLast('/', ""))
            locations = locations.search(path.substringAfterLast('/'), false)
            metadataFilters = WorkspaceMetadataFilters()
            refreshWorkspace()
        }
    }
    ToolEventRefreshEffect(
        activityPort = activityPort,
        toolIds = setOf("workspace:file", "javascript:execute"),
        onRefresh = refresh,
    )
    val showDotFiles = metadataFilters.showDotFiles
    val browseableFiles = remember(files, showDotFiles) { workspaceVisiblePaths(files, showDotFiles, WorkspaceFile::relativePath) }
    val browseableDirectories = remember(directories, showDotFiles) { workspaceVisiblePaths(directories, showDotFiles) { it } }
    val listing =
        remember(browseableFiles, currentDirectory, browseableDirectories, sort) {
            browseWorkspaceFiles(browseableFiles, currentDirectory, browseableDirectories, sort)
        }
    val search = WorkspaceFileSearchScope(query, searchAllFolders)
    val candidates = search.candidates(browseableFiles, listing.files)
    val matchingFiles = remember(candidates, query) { filterWorkspaceFiles(candidates, query) }
    val visibleFiles = remember(matchingFiles, metadataFilters) { metadataFilters.applyTo(matchingFiles) }
    val matchingDownloads = search.visibleDownloads(downloads, showDotFiles, matchingFiles)

    var importing by remember { mutableStateOf(false) }
    var importJob by remember { mutableStateOf<Job?>(null) }
    var pendingImports by remember { mutableStateOf(emptyList<WorkspacePendingImport>()) }

    /** Imports a native picker selection without reading the full file into UI memory. */
    fun importFiles(
        selected: List<File>,
        destination: String = currentDirectory,
    ) {
        if (importing || selected.isEmpty()) return
        val targetDirectory = destination
        importing = true
        pendingImports = selected.mapIndexed { index, file -> WorkspacePendingImport(index, targetDirectory, file.name) }
        status = "Importing ${selected.size} file(s)…"
        importJob =
            scope.launch {
                try {
                    importWorkspaceFiles(
                        selected,
                        targetDirectory,
                        workspaceFileService,
                        ::refreshWorkspace,
                        onProgress = { index, sent, total ->
                            pendingImports = updateWorkspacePendingImport(pendingImports, index, sent, total)
                        },
                        onFinished = { index -> pendingImports = pendingImports.filterNot { it.index == index } },
                        onImported = { imported -> files = files.filterNot { it.id == imported.id } + imported },
                        onFailure = { index, error -> pendingImports = markWorkspaceImportFailed(pendingImports, index, error) },
                    ) { status = it }
                } catch (cancelled: CancellationException) {
                    status = "Import cancelled."
                    pendingImports = pendingImports.filter { it.error != null }
                    throw cancelled
                } finally {
                    importing = false
                    importJob = null
                }
            }
    }
    val picker =
        rememberFilePickerLauncher { selected: PlatformFile? ->
            selected?.file?.let { importFiles(listOf(it)) }
        }
    val commands = rememberWorkspaceBatchCommands(workspaceFileService, modalRequester, refresh) { status = it }
    val internalDrag = remember { WorkspaceInternalDrag() }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .workspaceInternalDrag(internalDrag, currentDirectory, commands.enabled, { locations = locations.open(it) }) {
                items,
                destination,
                ->
                commands.moveFromDrag(items, destination) { status = it }
            }.workspaceExternalDrop(enabled = !importing) { importFiles(it) },
    ) {
        val controlsHeight = maxHeight * 0.42f
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
            ScrollableColumn(
                "File browser controls scrollbar",
                Modifier.heightIn(max = controlsHeight),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WorkspaceBrowserControls(
                    currentDirectory = currentDirectory,
                    query = query,
                    searchAllFolders = searchAllFolders,
                    onSearchScopeChange = { locations = locations.search(query, it) },
                    sort = sort,
                    onSort = { sort = sort.select(it) },
                    visibleFiles = visibleFiles.size,
                    metadataFilterButton = { WorkspaceMetadataFilterButton(metadataFilters, modalRequester) { metadataFilters = it } },
                    onImport = { if (!importing) picker.launch() },
                    breadcrumbDropTarget = { directory ->
                        Modifier
                            .workspaceInternalDragRegion(internalDrag, directory)
                            .workspaceExternalDrop(enabled = !importing) { importFiles(it, directory) }
                    },
                    onCreateFolder = {
                        modalRequester.request(
                            workspaceFolderCreationModal(scope, workspaceFileService, currentDirectory, { status = it }) {
                                directories = (directories + it).distinct().sorted()
                            },
                        )
                    },
                    onOpenParent = openParent,
                    canGoBack = locations.canGoBack,
                    canGoForward = locations.canGoForward,
                    onGoBack = { locations = locations.back() },
                    onGoForward = { locations = locations.forward() },
                    onNavigate = { locations = locations.open(it) },
                    onSync = {
                        scope.launch {
                            val result =
                                workspaceIo { workspaceFileService.syncMetadataWithFilesystem() }.getOrElse {
                                    status = "Workspace synchronization could not finish. Check file access and retry."
                                    return@launch
                                }
                            status = "Sync added=${result.added} updated=${result.updated} removed=${result.removed}"
                            refreshWorkspace()
                        }
                    },
                    onQueryChange = { locations = locations.search(it, searchAllFolders) },
                )
                WorkspaceMetadataNotice(query, candidates)
            }
            val saveAs = rememberWorkspaceSaveAs(workspaceFileService) { status = it }
            WorkspaceFileResults(
                activityPort = activityPort,
                listing = listing.matchingDirectories(query, search.crossFolder, browseableDirectories, sort),
                visibleFiles = visibleFiles,
                allFiles = browseableFiles,
                initialLoading = !hasLoaded,
                searchActive = query.isNotBlank(),
                pendingImports = pendingImports,
                onCancelImport = { importJob?.cancel() },
                onDismissImport = { index -> pendingImports = pendingImports.filterNot { it.index == index } },
                onDropFiles = { directory, selected -> importFiles(selected, directory) },
                canDropFiles = !importing,
                commands = commands,
                internalDrag = internalDrag,
                currentDirectory = currentDirectory,
                downloads = matchingDownloads,
                crossFolderSearch = search.crossFolder,
                downloadControls = downloadControls,
                sort = sort,
                workspaceFileService = workspaceFileService,
                modalRequester = modalRequester,
                refresh = refresh,
                setStatus = { status = it },
                onOpenDirectory = { locations = locations.open(it) },
                onOpenCanvas = { file ->
                    canvasSession.openDocument(
                        file.id,
                        onOpened = {
                            status = "Opened ${file.relativePath}"
                            canvasWorkspace?.reveal?.invoke()
                        },
                        onFailure = { status = it },
                    )
                },
                onImportSvg = { file ->
                    canvasSession.importSvg { workspaceFileService.readSvgForCanvas(file.id) }
                    canvasWorkspace?.reveal?.invoke()
                },
                onSaveAs = saveAs.open,
                onOpenWith = rememberWorkspaceOpenWith(workspaceFileService, modalRequester) { status = it },
                onPreviewPdf = workspacePdfPreviewAction(pdfViewer, modalRequester),
                onPreviewImage = workspaceImagePreviewAction(workspaceFileService, modalRequester),
                modifier = Modifier.weight(1f).workspaceParentShortcut(currentDirectory.isNotBlank(), openParent),
            )
            saveAs.cancel?.let { cancel -> TextButton(onClick = cancel) { ButtonLabel(Icons.Filled.Cancel, "Cancel export") } }
            WorkspaceCancelImport(importing, importJob)
            WorkspaceRefreshStatus(status, refreshFailed, refreshActive, refresh)
        }
    }
}

private fun workspacePdfPreviewAction(
    viewer: PdfViewerPort?,
    modalRequester: ComposeModalRequester,
): ((WorkspaceFile) -> Unit)? =
    viewer?.let { availableViewer ->
        { file ->
            modalRequester.request(
                ComposeContentModal(title = file.originalName) {
                    ComposePdfPreview(availableViewer, file.id)
                },
            )
        }
    }
