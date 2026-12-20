/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import de.heckenmann.danny.workspace.WorkspaceSkillPaths
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.UUID

/**
 * Snapshot persisted by the bundle store. The catalog will reference this revision, not the original folder.
 *
 * @property workspaceRelativePath Managed relative path suitable for a catalog reference.
 * @property manifest Parsed metadata from the stored SKILL.md.
 */
internal data class StoredAgentSkillBundle(
    val workspaceRelativePath: String,
    val manifest: AgentSkillManifest,
)

/**
 * Writes complete revisions inside the app-managed workspace.
 *
 * The supplied workspace is the application's active workspace, never a path from the import request.
 * An existing revision is never opened for writing or replaced.
 */
internal class AgentSkillBundleStorage(
    private val workspace: Path,
) {
    /** Validates the input, writes a fresh revision, and removes only that revision on failure. */
    fun store(
        directoryName: String,
        entries: List<AgentSkillBundleEntry>,
    ): StoredAgentSkillBundle {
        val bundle = validateAgentSkillBundle(directoryName, entries)
        val revisions = WorkspaceSkillPaths.ensureRevisions(workspace)
        val revision =
            if (supportsPosix(revisions)) {
                Files.createDirectory(revisions.resolve("bundle-${UUID.randomUUID()}"), ownerDirectoryPermissions())
            } else {
                Files.createDirectory(revisions.resolve("bundle-${UUID.randomUUID()}"))
            }
        try {
            bundle.entries.forEach { entry ->
                var parent = revision
                val parts = agentSkillPathComponents(entry.path)
                parts.dropLast(1).forEach { segment ->
                    parent = parent.resolve(segment)
                    createManagedDirectory(parent)
                }
                val target = parent.resolve(parts.last())
                val bytes = entry.bytes
                if (bytes == null) {
                    createManagedDirectory(target)
                } else {
                    Files.newOutputStream(target, StandardOpenOption.CREATE_NEW, LinkOption.NOFOLLOW_LINKS).use { it.write(bytes) }
                }
            }
        } catch (failure: Exception) {
            runCatching { deleteIncompleteRevision(revision) }.onFailure(failure::addSuppressed)
            throw failure
        }
        return StoredAgentSkillBundle("${WorkspaceSkillPaths.RELATIVE_REVISIONS}/${revision.fileName}", bundle.manifest)
    }

    /** Reads one regular file from a catalog-selected revision without returning any host path. */
    fun readResource(
        workspaceRelativePath: String,
        relativePath: String,
        maxBytes: Int = MAX_READ_BYTES,
    ): ByteArray {
        require(maxBytes in 1..MAX_READ_BYTES) { "Invalid skill resource read limit." }
        val revisionPath = managedRevisionParts(workspaceRelativePath)
        val components = agentSkillPathComponents(relativePath)

        return try {
            val root = workspace.toRealPath()
            val parent =
                (revisionPath + components.dropLast(1)).fold(root) { path, segment ->
                    val child = path.resolve(segment)
                    require(Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS) && child.toRealPath() == child) {
                        "Skill resource directory is unavailable."
                    }
                    child
                }
            val file = parent.resolve(components.last())
            require(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && file.toRealPath() == file) {
                "Skill resource must be a regular file in this revision."
            }
            val bytes =
                Files.newInputStream(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS).use { input ->
                    input.readNBytes(maxBytes + 1)
                }
            require(bytes.size <= maxBytes) { "Skill resource exceeds the $maxBytes byte read limit." }
            bytes
        } catch (_: IOException) {
            throw IllegalArgumentException("Skill resource is unavailable.")
        }
    }

    /** Reads authoritative instructions from the revision instead of any stored search metadata. */
    fun readManifest(
        directoryName: String,
        workspaceRelativePath: String,
    ): AgentSkillManifest = parseAgentSkillManifest(directoryName, readResource(workspaceRelativePath, "SKILL.md"))

    /** Discards only a revision created for an import that the catalog definitively rejected. */
    fun discardUnregistered(bundle: StoredAgentSkillBundle) {
        try {
            val revision =
                managedRevisionParts(bundle.workspaceRelativePath).fold(workspace.toRealPath()) { parent, segment ->
                    val child = parent.resolve(segment)
                    require(Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS) && child.toRealPath() == child) {
                        "Unregistered skill revision is unavailable."
                    }
                    child
                }
            deleteIncompleteRevision(revision)
        } catch (_: IOException) {
            throw IllegalStateException("Could not discard the unregistered skill revision.")
        }
    }

    private fun managedRevisionParts(workspaceRelativePath: String): List<String> =
        agentSkillPathComponents(workspaceRelativePath).also { parts ->
            require(
                parts.size == 3 &&
                    parts[0] == WorkspaceSkillPaths.SKILLS &&
                    parts[1] == WorkspaceSkillPaths.REVISIONS &&
                    revisionName.matches(parts[2]),
            ) {
                "Invalid managed skill revision."
            }
        }

    private fun createManagedDirectory(path: Path) {
        try {
            if (supportsPosix(requireNotNull(path.parent))) {
                Files.createDirectory(path, ownerDirectoryPermissions())
            } else {
                Files.createDirectory(path)
            }
        } catch (_: FileAlreadyExistsException) {
            require(Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) && path.toRealPath() == path) {
                "Managed skill storage is not a direct directory."
            }
        }
    }

    private fun deleteIncompleteRevision(revision: Path) {
        Files.walk(revision).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists)
        }
    }

    private fun supportsPosix(path: Path): Boolean = Files.getFileStore(path).supportsFileAttributeView("posix")

    private fun ownerDirectoryPermissions() = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))
}

private const val MAX_READ_BYTES = 4 * 1024 * 1024
private val revisionName = Regex("bundle-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")
