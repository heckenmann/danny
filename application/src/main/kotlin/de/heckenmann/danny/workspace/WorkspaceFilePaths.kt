/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.io.InterruptedIOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile

/**
 * Filesystem helpers for the managed workspace file area.
 *
 * Use cases: UC-0000023, UC-0000024, UC-0000026, UC-0000027, UC-0000031.
 */
internal object WorkspaceFilePaths {
    const val CANVAS_MIME_TYPE = "application/vnd.danny.canvas+xml"
    val TEXT_EXTENSIONS = setOf("txt", "md", "csv", "json", "xml", "log", "kt", "java", "draw", "jhd", "canvas")

    /** Returns the managed workspace root below an already resolved server data root. */
    fun workspaceRoot(serverDataRoot: Path): Path =
        serverDataRoot
            .also { require(it.isAbsolute) { "The managed workspace requires an absolute server data root" } }
            .normalize()
            .resolve("workspace")
            .normalize()
            .also { require(!Files.isSymbolicLink(it)) { "The managed workspace root cannot be a symbolic link" } }
            .also { it.createDirectories() }
            .toRealPath()

    /** Returns the managed workspace root directory, creating it when necessary. */
    fun workspaceRoot(databasePath: String): Path = workspaceRoot(serverDataRootFromDatabasePath(databasePath))

    /** Resolves the compatibility data root for tests and legacy direct service construction. */
    internal fun serverDataRootFromDatabasePath(databasePath: String): Path {
        if (databasePath.startsWith("jdbc:h2:mem:")) {
            return Path
                .of(System.getProperty("java.io.tmpdir"))
                .resolve("danny-memory-workspace-${ProcessHandle.current().pid()}")
                .toAbsolutePath()
                .normalize()
        }
        val raw = databasePath.removePrefix("jdbc:h2:file:").substringBefore(';')
        require(raw.isNotBlank()) { "A file-backed database path is required for the managed workspace" }
        val path = Path.of(raw).normalize()
        return requireNotNull(path.parent) { "The database path must have a parent directory" }
    }

    /** Resolves a workspace-relative file path and rejects path traversal. */
    fun resolveManagedPath(
        relativePath: String,
        databasePath: String,
    ): Path = resolveManagedPath(relativePath, workspaceRoot(databasePath))

    /** Resolves an existing managed path below an already resolved workspace root. */
    fun resolveManagedPath(
        relativePath: String,
        workspaceRoot: Path,
    ): Path {
        val root = workspaceRoot.toRealPath()
        val resolved = resolveWorkspacePath(relativePath, root)
        var current = root
        root.relativize(resolved).forEach { segment ->
            current = current.resolve(segment)
            require(!Files.isSymbolicLink(current)) { "Managed workspace paths cannot contain symbolic links" }
            require(current.toRealPath().startsWith(root)) { "Path escapes workspace root" }
        }
        require(resolved.isRegularFile(NOFOLLOW_LINKS)) { "Workspace file does not exist" }
        return resolved.toRealPath().also { require(it.startsWith(root)) { "Path escapes workspace root" } }
    }

    /** Resolves a workspace-relative path and rejects path traversal without requiring the file to exist. */
    fun resolveWorkspacePath(
        relativePath: String,
        databasePath: String,
    ): Path = resolveWorkspacePath(relativePath, workspaceRoot(databasePath))

    /** Resolves a workspace-relative path below an already resolved workspace root. */
    fun resolveWorkspacePath(
        relativePath: String,
        workspaceRoot: Path,
    ): Path {
        val root = workspaceRoot.toAbsolutePath().normalize()
        val resolved = root.resolve(normalizeRelativePath(relativePath)).normalize()
        require(resolved.startsWith(root)) { "Path escapes workspace root" }
        requireUnmanagedSkillPath(resolved, root)
        return resolved
    }

    /** Walks ordinary workspace entries without descending into private skill revisions or following links. */
    fun visitUnmanagedEntries(
        root: Path,
        directory: (Path) -> Unit = {},
        file: (Path) -> Unit = {},
    ) {
        Files.walkFileTree(
            root,
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(
                    dir: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    if (isSkillRevisionPath(root.relativize(dir))) return FileVisitResult.SKIP_SUBTREE
                    if (dir != root) directory(dir)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(
                    path: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    if (attrs.isRegularFile && !isSkillRevisionPath(root.relativize(path))) file(path)
                    return FileVisitResult.CONTINUE
                }
            },
        )
    }

    private fun isSkillRevisionPath(relative: Path): Boolean =
        relative.nameCount >= 2 &&
            matchesSegment(relative, 0, WorkspaceSkillPaths.SKILLS) &&
            matchesSegment(relative, 1, WorkspaceSkillPaths.REVISIONS)

    private fun matchesSegment(
        path: Path,
        index: Int,
        name: String,
    ): Boolean =
        path
            .getName(index)
            .toString()
            .trimEnd(' ', '.')
            .equals(name, ignoreCase = true)

    /** Protects skill revisions from generic workspace paths, including aliases to existing parents. */
    fun requireUnmanagedSkillPath(
        target: Path,
        root: Path,
        allowSkillParent: Boolean = true,
    ) {
        fun rejectReserved(relative: Path) {
            val isSkillParent = relative.nameCount == 1 && matchesSegment(relative, 0, WorkspaceSkillPaths.SKILLS)
            require(!isSkillRevisionPath(relative) && (allowSkillParent || !isSkillParent)) {
                "Managed skill revisions must be accessed through the Skills catalog."
            }
        }
        rejectReserved(root.relativize(target))
        if (!Files.isDirectory(root)) return
        val canonicalRoot = root.toRealPath()
        val existing = generateSequence(target) { it.parent }.first { Files.exists(it, NOFOLLOW_LINKS) }
        val canonicalExisting =
            try {
                existing.toRealPath()
            } catch (_: NoSuchFileException) {
                // A dangling alias is handled by the actual open or create operation.
                return
            }
        if (canonicalExisting.startsWith(canonicalRoot)) {
            rejectReserved(canonicalRoot.relativize(canonicalExisting.resolve(existing.relativize(target))))
        }
    }

    /** Returns a path relative to the managed workspace root. */
    fun relativePath(
        path: Path,
        databasePath: String,
    ): String = relativePath(path, workspaceRoot(databasePath))

    /** Returns a path relative to an already resolved workspace root. */
    fun relativePath(
        path: Path,
        workspaceRoot: Path,
    ): String {
        val root = workspaceRoot.toAbsolutePath().normalize()
        val target = path.toRealPath()
        require(target.startsWith(root)) { "Path escapes workspace root" }
        return root.relativize(target).joinToString("/")
    }

    /** Normalizes persisted workspace-relative paths to a platform-neutral form. */
    fun normalizeRelativePath(path: String): String = path.replace('\\', '/').trim().removePrefix("/")

    /** Sanitizes a workspace subdirectory name. */
    fun safeDirectoryName(name: String): String =
        safeFileName(name)
            .replace(" ", "-")
            .ifBlank { "generated" }

    /** Finds a non-existing destination path for a requested filename. */
    fun uniqueDestination(
        directory: Path,
        requestedName: String,
    ): Path {
        val safeName = safeFileName(requestedName)
        val base = safeName.substringBeforeLast('.', safeName)
        val extension = safeName.substringAfterLast('.', "").let { if (it.isBlank() || it == safeName) "" else ".$it" }
        var candidate = directory.resolve("$base$extension")
        var index = 1
        while (candidate.exists()) {
            candidate = directory.resolve("$base-$index$extension")
            index++
        }
        return candidate
    }

    /** Sanitizes a user-facing filename for managed storage. */
    fun safeFileName(name: String): String =
        Path
            .of(name)
            .fileName
            .toString()
            .ifBlank { "file" }
            .replace(Regex("""[^\w.\- ]"""), "_")

    /** Preserves the current extension when a rename request omits it. */
    fun preserveExtensionIfMissing(
        source: Path,
        requestedName: String,
    ): String =
        if (Path.of(requestedName).extension.isBlank() && source.extension.isNotBlank()) {
            "$requestedName.${source.extension}"
        } else {
            requestedName
        }

    /** Detects MIME type with stable fallbacks for workspace-supported formats. */
    fun detectMimeType(path: Path): String =
        Files.probeContentType(path)
            ?: when (path.extension.lowercase()) {
                "txt", "md", "csv", "json", "xml", "kt", "java", "log" -> "text/plain"
                "draw", "jhd", "canvas" -> CANVAS_MIME_TYPE
                "pdf" -> "application/pdf"
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                "gif" -> "image/gif"
                else -> "application/octet-stream"
            }

    /** Computes a streamed digest; read-only callers can opt into cooperative interruption. */
    fun sha256(
        path: Path,
        cancellable: Boolean = false,
        noFollowLinks: Boolean = false,
    ): String {
        if (cancellable) checkHashCancellation()
        val digest = MessageDigest.getInstance("SHA-256")
        val stream = if (noFollowLinks) Files.newInputStream(path, NOFOLLOW_LINKS) else Files.newInputStream(path)
        stream.use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                if (cancellable) checkHashCancellation()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        if (cancellable) checkHashCancellation()
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun checkHashCancellation() {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Workspace file hashing cancelled.")
    }
}
