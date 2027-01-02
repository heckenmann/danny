/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.WorkspaceDirectoryReplacementRevision
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

private const val MAX_DIRECTORY_MUTATION_ENTRIES = 10_000

/** Source tree and fresh target validated before the first directory mutation. */
internal data class WorkspaceDirectoryTransferPlan(
    /** Existing canonical managed source directory. */
    val source: Path,
    /** A single new child of a canonical managed destination directory. */
    val target: Path,
    /** Canonical managed root used for scoped record mapping. */
    val root: Path,
    /** Validated source entries in parent-before-descendant order. */
    val entries: List<Path>,
)

/** Creates workspace directories while rejecting links and paths outside the root. */
internal object WorkspaceFileDirectories {
    /** Validates a complete tree without following links, changing the filesystem, or materializing file contents. */
    fun planTransfer(
        workspaceRoot: Path,
        sourcePath: String,
        destinationDirectory: String,
        requestedName: String?,
        expectedDestination: WorkspaceDirectoryReplacementRevision? = null,
    ): WorkspaceDirectoryTransferPlan {
        val root = workspaceRoot.toRealPath()
        val source = existing(sourcePath, root, asSource = true)
        val parent = existing(destinationDirectory, root, asSource = false)
        require(!parent.startsWith(source)) { "A folder cannot be transferred into itself or a descendant" }
        val name = requestedName ?: source.fileName.toString()
        require(name.isNotBlank() && name == name.trim() && name != "." && name != "..") { "Invalid workspace entry name" }
        require(name.none { it in "/\\:" || it.isISOControl() }) { "Invalid workspace entry name" }
        val target = parent.resolve(name)
        WorkspaceFilePaths.requireUnmanagedSkillPath(target, root, allowSkillParent = false)
        val targetRelative = root.relativize(target).joinToString("/")
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            // Keep "Keep both" available, but never offer (or accept) replacing the source or its ancestor.
            if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS) && source.toRealPath().startsWith(target.toRealPath())) {
                throw WorkspaceDestinationConflict(targetRelative)
            }
            val revision = directoryReplacementRevision(root, target)
            if (expectedDestination == null || revision == null || revision != expectedDestination) {
                throw WorkspaceDestinationConflict(targetRelative, directoryReplacement = revision)
            }
        } else if (expectedDestination != null) {
            throw WorkspaceDestinationConflict(targetRelative)
        }
        val entries =
            Files.walk(source).use { entries ->
                entries
                    .limit(MAX_DIRECTORY_MUTATION_ENTRIES.toLong() + 1)
                    .peek { entry ->
                        validateTransferEntry(entry, root)
                    }.toList()
            }
        require(entries.size <= MAX_DIRECTORY_MUTATION_ENTRIES) { "Workspace directory contains too many entries" }
        return WorkspaceDirectoryTransferPlan(source, target, root, entries)
    }

    private fun directoryReplacementRevision(
        root: Path,
        target: Path,
    ): WorkspaceDirectoryReplacementRevision? =
        if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
            WorkspaceDirectoryReplacementRevisionReader.read(root, target)
        } else {
            null
        }

    private fun validateTransferEntry(
        entry: Path,
        root: Path,
    ) {
        checkLocalCopyCancellation()
        val attrs = Files.readAttributes(entry, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        require(attrs.isRegularFile || attrs.isDirectory) { "Workspace directory contains an unsupported entry" }
        require(entry.toRealPath() == entry) { "Workspace directory contains an aliased entry" }
        WorkspaceFilePaths.requireUnmanagedSkillPath(entry, root, allowSkillParent = false)
        if (isWorkspaceTransferPartial(entry)) throw WorkspaceDirectoryTransferInProgress()
    }

    /** Resolves a selected directory without creating it or following symbolic links. */
    fun existing(
        relativePath: String,
        workspaceRoot: Path,
        asSource: Boolean,
    ): Path {
        val root = workspaceRoot.toRealPath()
        if (relativePath.isEmpty()) {
            require(!asSource) { "The workspace root cannot be mutated" }
            return root
        }
        val segments = relativePath.split('/')
        require(segments.none { it.isEmpty() || it == "." || it == ".." || ':' in it || '\\' in it }) {
            "Workspace directory must be a relative path"
        }
        var current = root
        for (segment in segments) {
            current = current.resolve(segment)
            require(Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) { "Workspace directory is unavailable" }
            require(current.toRealPath().startsWith(root)) { "Workspace directory escapes the workspace" }
        }
        WorkspaceFilePaths.requireUnmanagedSkillPath(current, root, allowSkillParent = !asSource)
        return current
    }

    fun ensure(
        directory: Path,
        root: Path,
    ) {
        require(directory.startsWith(root)) { "Workspace directory escapes the workspace" }
        WorkspaceFilePaths.requireUnmanagedSkillPath(directory, root)
        var current = root
        root.relativize(directory).forEach { segment ->
            current = current.resolve(segment)
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                require(Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) { "Workspace path contains a symbolic link or file" }
            } else {
                Files.createDirectory(current)
            }
            require(current.toRealPath().startsWith(root)) { "Workspace directory escapes the workspace" }
        }
    }
}
