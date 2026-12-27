/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.knowledge.WorkspaceFileStore
import de.heckenmann.danny.protocol.TextFileWriteIntent
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service
import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.time.Instant
import java.util.UUID
import kotlin.io.path.fileSize

private const val MAX_GENERATED_TEXT_BYTES = 50 * 1024 * 1024

/**
 * Manages imported user files in the application workspace below the server data root.
 *
 * Use cases: UC-0000023, UC-0000024, UC-0000025, UC-0000026, UC-0000027, UC-0000031.
 */
@Service
class WorkspaceFileService
    @Autowired
    constructor(
        private val store: WorkspaceFileStore,
        @Qualifier("serverDataRoot")
        private val serverDataRoot: Path,
        private val mimeDetector: WorkspaceMimeTypeDetector = WorkspaceMimeTypeDetector(),
        private val activityEvents: WorkspaceFileActivityEventBus? = null,
    ) {
        /** Compatibility constructor for direct tests and legacy callers. */
        constructor(
            store: WorkspaceFileStore,
            databasePath: String,
            mimeDetector: WorkspaceMimeTypeDetector = WorkspaceMimeTypeDetector(),
            activityEvents: WorkspaceFileActivityEventBus? = null,
        ) : this(store, WorkspaceFilePaths.serverDataRootFromDatabasePath(databasePath), mimeDetector, activityEvents)

        private val contentOperations = WorkspaceFileContentOperations(store, mimeDetector, ::resolveManagedPath)
        private val syncOperations = WorkspaceFileSyncOperations(store, ::workspaceRoot, mimeDetector, ::recordActivity)
        private val folderMoves = WorkspaceDirectoryMoves(store, ::workspaceRoot)
        private val folderCopies = WorkspaceDirectoryCopies(store, ::workspaceRoot, mimeDetector)
        private val deletionOperations =
            WorkspaceFileDeletionOperations(store, syncOperations, ::workspaceRoot, ::resolveManagedPath) { message, path, operation ->
                recordActivity(message, path, operation)
            }
        private val importOperations =
            WorkspaceFileImportOperations(
                dataRoot = { serverDataRoot },
                resolveDirectory = ::resolveWorkspaceDirectory,
                recordFile = ::recordManagedFile,
                recordActivity = ::recordActivity,
            )
        private val transferOperations =
            WorkspaceFileTransferOperations(
                findByPath = { requireFileWithoutContent(null, it) },
                resolvePath = ::resolveManagedPath,
                prepareTarget = ::prepareNewWorkspaceTarget,
                persist = store::saveWorkspaceFile,
                workspaceRoot = ::workspaceRoot,
                mimeDetector = mimeDetector,
                recordActivity = ::recordActivity,
            )

        init {
            workspaceRoot()
        }

        private val writeOperations =
            WorkspaceFileWriteOperations(
                ::workspaceRoot,
                WorkspaceFileDirectories::ensure,
                ::recordManagedFile,
                ::recordActivity,
            )
        private val renameOperations =
            WorkspaceFileRenameOperations(store, ::resolveManagedPath, ::workspaceRoot, mimeDetector, ::recordActivity)

        /**
         * Returns the managed workspace root directory, creating it when necessary.
         *
         * @return Absolute normalized workspace directory
         * @see docs/usecases/uc_0000023_import_workspace_file.md
         */
        fun workspaceRoot(): Path = WorkspaceFilePaths.workspaceRoot(serverDataRoot)

        /** Lists all workspace-relative directories, including empty directories. */
        fun listDirectories(): List<String> = listWorkspaceDirectories(workspaceRoot())

        /** Creates one directory below the supplied workspace-relative parent directory. */
        fun createDirectory(
            parentDirectory: String,
            name: String,
        ): String {
            val normalizedName = name.trim()
            require(normalizedName.isNotBlank() && normalizedName !in setOf(".", "..")) { "Folder name must not be blank" }
            require('/' !in normalizedName && '\\' !in normalizedName) { "Folder name must not contain a path separator" }
            require(WorkspaceFilePaths.safeFileName(normalizedName) == normalizedName) { "Folder name contains unsupported characters" }
            val parent = resolveWorkspaceDirectory(parentDirectory)
            val directory = parent.resolve(normalizedName).normalize()
            require(directory.parent == parent) { "Folder must be a direct child of its parent" }
            WorkspaceFileDirectories.ensure(directory, workspaceRoot().toRealPath())
            return WorkspaceFilePaths.relativePath(directory, workspaceRoot()).also {
                recordActivity("Workspace folder created: $it.", it, "create-directory")
            }
        }

        private fun resolveWorkspaceDirectory(directoryName: String): Path {
            val normalized = directoryName.replace('\\', '/').trim('/')
            if (normalized.isBlank()) return workspaceRoot()
            val path = Path.of(normalized)
            require(!path.isAbsolute) { "Workspace directory must be relative" }
            require(normalized.split('/').none { it == "." || it == ".." }) { "Workspace directory traversal is not allowed" }
            val root = workspaceRoot().toRealPath()
            val directory = root.resolve(normalized).normalize()
            require(directory.startsWith(root)) { "Workspace directory escapes the workspace" }
            WorkspaceFileDirectories.ensure(directory, root)
            return directory
        }

        /**
         * Imports one external file into the managed workspace.
         *
         * @param source Existing user-selected file
         * @return Persisted metadata for the imported copy
         * @see docs/usecases/uc_0000023_import_workspace_file.md
         */
        fun importFile(source: File): WorkspaceFileRecord = importOperations.importFile(source, ::importVerifiedFile)

        /**
         * Imports file bytes supplied by a presentation or transport adapter.
         *
         * @param originalName User-provided source filename
         * @param bytes Complete source file contents
         * @return Persisted metadata for the imported copy
         */
        fun importFile(
            originalName: String,
            bytes: ByteArray,
        ): WorkspaceFileRecord = syncOperations.managedMutation { importOperations.importFile(originalName, bytes) }

        internal fun importVerifiedFile(
            directory: String,
            name: String,
            partial: Path,
        ): WorkspaceFileRecord = syncOperations.managedMutation { importOperations.importVerifiedFile(directory, name, partial) }

        /** Imports file bytes into a workspace-relative directory. */
        fun importFile(
            directoryName: String,
            originalName: String,
            bytes: ByteArray,
        ): WorkspaceFileRecord = syncOperations.managedMutation { importOperations.importFile(directoryName, originalName, bytes) }

        /**
         * Creates a managed workspace file from application-owned bytes.
         *
         * @param directoryName Workspace subdirectory such as `canvas` or `generated`
         * @param requestedName Preferred filename
         * @param bytes File bytes to persist
         * @param mimeType Optional MIME type override
         * @return Persisted workspace metadata
         * @see docs/usecases/uc_0000031_save_and_open_canvas_workspace_file.md
         */
        fun createManagedFile(
            directoryName: String,
            requestedName: String,
            bytes: ByteArray,
            mimeType: String? = null,
        ): WorkspaceFileRecord =
            syncOperations.managedMutation { importOperations.createManagedFile(directoryName, requestedName, bytes, mimeType) }

        internal fun recordManagedFile(
            destination: Path,
            originalName: String,
            mimeType: String? = null,
            sizeBytes: Long? = null,
            sha256: String? = null,
        ): WorkspaceFileRecord =
            syncOperations.managedMutation {
                val before = Files.readAttributes(destination, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                val beforeChangeTime = readWorkspaceChangeTime(destination)
                val now = Instant.now()
                val relativePath = WorkspaceFilePaths.relativePath(destination, workspaceRoot())
                val existing = store.recordAtWorkspacePath(relativePath)
                val record =
                    WorkspaceFileRecord(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        relativePath = relativePath,
                        originalName = WorkspaceFilePaths.safeFileName(originalName),
                        mimeType = mimeType ?: mimeDetector.detect(destination),
                        sizeBytes = sizeBytes ?: destination.fileSize(),
                        sha256 = sha256 ?: WorkspaceFilePaths.sha256(destination),
                        extractedText = null,
                        importedAt = existing?.importedAt ?: now,
                        updatedAt = now,
                    )
                store.saveWorkspaceFile(record)
                syncOperations.rememberWrite(record, before, if (sha256 == null) beforeChangeTime else null)
                record
            }

        /** Returns all imported workspace files. Use cases: UC-0000024, UC-0000027. */
        fun listFiles(): List<WorkspaceFileRecord> = syncOperations.listFreshFiles()

        /**
         * Reconciles filesystem content below the managed workspace with persisted metadata.
         *
         * Use cases: UC-0000026.
         */
        fun syncMetadataWithFilesystem(): WorkspaceSyncResult = syncOperations.syncMetadataWithFilesystem()

        /**
         * Resolves a file by ID or relative path.
         *
         * @param id Optional workspace file ID
         * @param path Optional workspace-relative path
         * @return Matching file record
         * @see docs/usecases/uc_0000027_analyze_workspace_file_via_tool.md
         */
        fun requireFile(
            id: String?,
            path: String?,
        ): WorkspaceFileRecord = requireResolvedFile(id, path, readContent = true)

        /** Resolves a managed file by ID or path without hashing before bounded content reads. */
        internal fun requireFileWithoutContent(
            id: String?,
            path: String?,
        ): WorkspaceFileRecord = requireResolvedFile(id, path, readContent = false)

        private fun requireResolvedFile(
            id: String?,
            path: String?,
            readContent: Boolean,
        ): WorkspaceFileRecord =
            syncOperations.resolveFile(id, path, readContent)
                ?: throw de.heckenmann.danny.error.WorkspaceFileException(
                    summary = "File not found",
                    detail = "The requested workspace file was not found. Import the file or check the path.",
                    retryable = false,
                )

        /** Resolves a managed relative path without reading content ahead of a bounded session. */
        internal fun resolveFileForRange(path: String): WorkspaceFileRecord? = syncOperations.resolveFileForRange(path)

        /** Resolves the current record for a bounded content read without a complete content scan. */
        internal fun resolveRangePath(id: String): Path = syncOperations.resolveRangePath(id)

        /**
         * Deletes a managed file and its metadata.
         *
         * @param id Workspace file ID
         * @return true when a file was deleted
         * @see docs/usecases/uc_0000024_manage_workspace_files.md
         */
        fun deleteFile(id: String): Boolean = deletionOperations.file(id)

        /** Validates a typed document and deletes its record within the same managed mutation as saves. */
        internal fun deleteStructuredDocument(
            id: String,
            verifyCurrent: () -> WorkspaceFileRecord,
        ): Boolean = deletionOperations.structuredDocument(id, verifyCurrent)

        /** Deletes a workspace directory, optionally including all nested files and directories. */
        fun deleteDirectory(
            relativePath: String,
            recursive: Boolean = false,
        ): WorkspaceDirectoryDeletion = deletionOperations.directory(relativePath, recursive)

        /**
         * Renames a managed file and updates persisted metadata.
         *
         * @param id Workspace file ID
         * @param requestedName New filename
         * @return Updated file record
         * @see docs/usecases/uc_0000024_manage_workspace_files.md
         */
        fun renameFile(
            id: String,
            requestedName: String,
        ): WorkspaceFileRecord = syncOperations.managedMutation { renameOperations.rename(id, requestedName) }

        /** Copies a managed regular file to a new path within the managed workspace. */
        fun copyFile(
            sourcePath: String,
            targetPath: String,
        ): WorkspaceFileRecord = syncOperations.managedTransfer { transferOperations.copy(sourcePath, targetPath) }

        /** Moves a managed regular file to a new path within the managed workspace. */
        fun moveFile(
            sourcePath: String,
            targetPath: String,
        ): WorkspaceFileRecord = syncOperations.managedTransfer { transferOperations.move(sourcePath, targetPath) }

        /** Moves a managed directory on its current filesystem without changing the IDs of its files. */
        internal fun moveSelectedDirectory(
            source: String,
            destination: String,
            requestedName: String?,
        ): String =
            syncOperations.managedTransfer {
                folderMoves.move(source, destination, requestedName).also {
                    recordActivity("Workspace folder moved: $source to $it.", it, "move-directory")
                }
            }

        /** Copies a managed folder into a fresh destination and assigns new identities to its files. */
        internal fun copySelectedDirectory(
            source: String,
            destination: String,
            requestedName: String?,
        ): String =
            syncOperations.managedTransfer {
                folderCopies.copy(source, destination, requestedName).also {
                    recordActivity("Workspace folder copied: $source to $it.", it, "copy-directory")
                }
            }

        /** Transfers the selected file identity into an existing managed directory without replacing a destination. */
        internal fun transferSelectedFile(
            id: String,
            destinationDirectory: String,
            move: Boolean,
            requestedName: String? = null,
        ): WorkspaceFileRecord =
            syncOperations.managedTransfer {
                val source = requireFileWithoutContent(id, null)
                val root = workspaceRoot().toRealPath()
                val directory = WorkspaceFileDirectories.existing(destinationDirectory, root, asSource = false)
                val name = requestedName ?: source.relativePath.substringAfterLast('/')
                require(name.isNotBlank() && name == name.trim() && name != "." && name != "..") { "Invalid workspace entry name" }
                require(name.none { it in "/\\:" || it.isISOControl() }) { "Invalid workspace entry name" }
                val destination = directory.resolve(name)
                WorkspaceFilePaths.requireUnmanagedSkillPath(destination, root)
                val target = root.relativize(destination).joinToString("/")
                if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) throw WorkspaceDestinationConflict(target)
                try {
                    if (move) transferOperations.move(source.relativePath, target) else transferOperations.copy(source.relativePath, target)
                } catch (_: FileAlreadyExistsException) {
                    throw WorkspaceDestinationConflict(target)
                }
            }

        /**
         * Computes the current SHA-256 hash for a managed file.
         *
         * Use cases: UC-0000027.
         */
        fun hash(record: WorkspaceFileRecord): String = contentOperations.hash(record)

        /**
         * Reads bounded UTF-8 text from a managed file.
         *
         * Use cases: UC-0000027.
         */
        fun readText(record: WorkspaceFileRecord): String = contentOperations.readText(record)

        /** Uses the observed type or sniffs bytes already captured by the same bounded read. */
        internal fun mimeForBoundedBytes(
            record: WorkspaceFileRecord,
            bytes: ByteArray,
        ): String = if (record.sha256 == null) mimeDetector.detect(bytes) else record.mimeType

        /**
         * Reads at most [maximumBytes] from a managed binary file.
         *
         * The limit is checked against the current filesystem entry as well as while reading, so a
         * stale metadata record cannot cause an unbounded allocation.
         */
        fun readBytes(
            record: WorkspaceFileRecord,
            maximumBytes: Long,
        ): ByteArray = contentOperations.readBytes(record, maximumBytes)

        /**
         * Creates a new UTF-8 file below the managed workspace without replacing an existing entry.
         *
         * @param relativePath Workspace-relative target path
         * @param content Text content to write
         * @return Updated managed workspace record
         */
        fun writeText(
            relativePath: String,
            content: String,
        ): WorkspaceFileRecord = createText(relativePath, content, MAX_GENERATED_TEXT_BYTES)

        /** Creates a new managed text file and rejects any existing destination. */
        internal fun createText(
            relativePath: String,
            content: String,
            maximumBytes: Int,
        ): WorkspaceFileRecord = syncOperations.managedMutation { writeOperations.createText(relativePath, content, maximumBytes) }

        /** Replaces a complete observed revision without silently overwriting a newer edit. */
        internal fun replaceTextAtRevision(
            relativePath: String,
            content: String,
            maximumBytes: Int,
            revision: TextFileWriteIntent.Replace,
        ): WorkspaceFileRecord =
            syncOperations.managedMutation { writeOperations.publishText(relativePath, content, maximumBytes, revision) }

        /** Saves an editor revision without creating or changing the identity of the selected record. */
        internal fun saveEditorText(
            id: String,
            content: String,
            maximumBytes: Int,
            revision: TextFileWriteIntent.Replace,
        ): WorkspaceFileRecord =
            syncOperations.managedMutation {
                validateWorkspaceEditorInput(content, maximumBytes)
                val expected = requireFile(id, null)
                require(readForEditor(id, maximumBytes).revision == revision.expectedSha256) {
                    "WRITE_CONFLICT: reopen the current document before saving"
                }
                publishManagedText(expected, content, maximumBytes, revision)
            }

        /** Replaces a typed document without letting a new workspace record inherit an older edit. */
        internal fun saveStructuredDocument(
            expected: WorkspaceFileRecord,
            content: String,
            maximumBytes: Int,
            revision: TextFileWriteIntent.Replace,
        ): WorkspaceFileRecord =
            syncOperations.managedMutation {
                require(requireFile(expected.id, null) == expected) { "WRITE_CONFLICT: workspace record changed" }
                publishManagedText(expected, content, maximumBytes, revision)
            }

        private fun publishManagedText(
            expected: WorkspaceFileRecord,
            content: String,
            maximumBytes: Int,
            revision: TextFileWriteIntent.Replace,
        ): WorkspaceFileRecord =
            writeOperations
                .publishText(expected.relativePath, content, maximumBytes, revision) { destination ->
                    persistEditorText(expected, destination)
                }.also {
                    recordActivity("Workspace file edited: ${it.relativePath}.", it.relativePath, "write", it.mimeType, it.sizeBytes)
                }

        private fun persistEditorText(
            expected: WorkspaceFileRecord,
            destination: Path,
        ): WorkspaceFileRecord {
            val updated =
                expected.copy(
                    sizeBytes = destination.fileSize(),
                    sha256 = WorkspaceFilePaths.sha256(destination),
                    extractedText = null,
                    updatedAt = Instant.now(),
                )
            require(store.updateWorkspaceFileContent(expected, updated)) { "WRITE_CONFLICT: workspace record changed" }
            return updated
        }

        /** Creates each missing parent only after confirming it is not a link escaping [root]. */
        private fun prepareNewWorkspaceTarget(relativePath: String): Path {
            val target = WorkspaceFilePaths.resolveWorkspacePath(relativePath, workspaceRoot())
            val root = workspaceRoot().toRealPath()
            val parent = requireNotNull(target.parent) { "Workspace file must have a parent directory" }
            WorkspaceFileDirectories.ensure(parent, root)
            require(!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) { "Workspace target already exists" }
            return target
        }

        /**
         * Extracts and caches text from a managed PDF.
         *
         * Use cases: UC-0000027.
         */
        fun extractPdfText(record: WorkspaceFileRecord): WorkspaceFileText = contentOperations.extractPdfText(record)

        /**
         * Renders one PDF page into a toolkit-neutral PNG preview and records it as a generated workspace file.
         *
         * Use cases: UC-0000027.
         */
        fun renderPdfPage(
            record: WorkspaceFileRecord,
            page: Int,
        ): WorkspaceFileRecord = contentOperations.renderPdfPage(requireFile(record.id, null), page, ::createManagedFile)

        /**
         * Reads image dimensions and metadata.
         */
        fun imageInfo(record: WorkspaceFileRecord): WorkspaceImageInfo = contentOperations.imageInfo(record)

        /**
         * Returns bounded base64 bytes for image/tool transport.
         */
        fun imageBytes(record: WorkspaceFileRecord): WorkspaceImageBytes = contentOperations.imageBytes(record)

        /** Detects a managed file MIME type from bounded content bytes and returns its metadata. */
        fun detectMimeType(record: WorkspaceFileRecord): WorkspaceMimeTypeInfo = contentOperations.detectMimeType(record)

        /** Detects MIME from the same authorized snapshot that native analysis will send. */
        internal fun detectNativeAnalysisMime(bytes: ByteArray): String = mimeDetector.detectNativeAnalysisMime(bytes)

        /**
         * Resolves a workspace-relative path and guarantees it stays inside the managed workspace.
         */
        fun resolveManagedPath(relativePath: String): Path = WorkspaceFilePaths.resolveManagedPath(relativePath, workspaceRoot())

        private fun recordActivity(
            message: String,
            relativePath: String? = null,
            operation: String? = null,
            mimeType: String? = null,
            sizeBytes: Long? = null,
        ) {
            activityEvents?.publish(WorkspaceFileActivity(message, relativePath, operation, mimeType = mimeType, sizeBytes = sizeBytes))
        }
    }
