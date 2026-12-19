package de.heckenmann.danny.knowledge.skills

import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions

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
        val root = workspace.toRealPath()
        val skills = root.resolve("skills")
        createManagedDirectory(skills)
        val revisions = skills.resolve(".revisions")
        createManagedDirectory(revisions)
        val revision =
            if (supportsPosix(revisions)) {
                Files.createTempDirectory(revisions, "bundle-", ownerDirectoryPermissions())
            } else {
                Files.createTempDirectory(revisions, "bundle-")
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
        return StoredAgentSkillBundle("skills/.revisions/${revision.fileName}", bundle.manifest)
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
