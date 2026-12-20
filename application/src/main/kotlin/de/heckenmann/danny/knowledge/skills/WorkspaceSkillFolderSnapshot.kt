/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import de.heckenmann.danny.protocol.LocalSkillBundleLimits
import de.heckenmann.danny.workspace.WorkspaceFilePaths
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardOpenOption.READ
import java.nio.file.attribute.BasicFileAttributes

/** Read-only snapshot for an already authorized workspace file operation; does not authorize the caller. */
internal fun readWorkspaceSkillFolder(
    workspaceRoot: Path,
    sourcePath: String,
    isCancelled: () -> Boolean,
): ValidatedAgentSkillBundle {
    agentSkillPathComponents(sourcePath)
    try {
        require(Files.isDirectory(workspaceRoot, NOFOLLOW_LINKS)) { "The active workspace is unavailable." }
        val root = workspaceRoot.toRealPath()
        val source = WorkspaceFilePaths.resolveWorkspacePath(sourcePath, root)
        WorkspaceFilePaths.requireUnmanagedSkillPath(source, root, allowSkillParent = false)
        val snapshot = WorkspaceSkillFolderSnapshot(root, source, isCancelled)
        return validateAgentSkillBundle(source.fileName.toString(), snapshot.read())
    } catch (_: IOException) {
        throw IllegalArgumentException("The selected workspace skill folder could not be read.")
    }
}

private class WorkspaceSkillFolderSnapshot(
    private val root: Path,
    private val source: Path,
    private val isCancelled: () -> Boolean,
) {
    private val entries = mutableListOf<AgentSkillBundleEntry>()
    private var bytesRead = 0

    fun read(): List<AgentSkillBundleEntry> {
        requireDirectoryChain(source)
        Files.walkFileTree(
            source,
            emptySet(),
            LocalSkillBundleLimits.MAX_PATH_DEPTH + 1,
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(
                    dir: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    requireDirectoryChain(dir)
                    if (dir != source) entries.add(AgentSkillBundleEntry(admit(dir), null))
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(
                    file: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    require(attrs.isRegularFile) { "A skill folder cannot contain links, special files, or excessively deep paths." }
                    val relativePath = admit(file)
                    requireDirectoryChain(file.parent)
                    requireSameFile(file, attrs)
                    val readLimit = minOf(LocalSkillBundleLimits.MAX_FILE_BYTES, LocalSkillBundleLimits.MAX_BUNDLE_BYTES - bytesRead)
                    require(attrs.size() <= readLimit) { "Skill files exceed the 4 MiB file or 16 MiB bundle limit." }
                    val bytes = Files.newInputStream(file, READ, NOFOLLOW_LINKS).use { it.readNBytes(readLimit + 1) }
                    require(bytes.size <= readLimit) { "Skill files exceed the 4 MiB file or 16 MiB bundle limit." }
                    requireDirectoryChain(file.parent)
                    requireSameFile(file, attrs)
                    bytesRead += bytes.size
                    entries.add(AgentSkillBundleEntry(relativePath, bytes))
                    return FileVisitResult.CONTINUE
                }
            },
        )
        requireDirectoryChain(source)
        return entries.toList()
    }

    private fun admit(path: Path): String {
        require(entries.size < LocalSkillBundleLimits.MAX_ENTRIES) { "A skill bundle may contain at most 256 entries." }
        val relativePath = source.relativize(path).joinToString("/")
        agentSkillPathComponents(relativePath)
        return relativePath
    }

    private fun requireDirectoryChain(directory: Path) {
        if (isCancelled()) throw InterruptedException("Skill folder reading was cancelled.")
        var current = root
        require(Files.isDirectory(current, NOFOLLOW_LINKS)) { "The active workspace is unavailable." }
        for (part in root.relativize(directory)) {
            current = current.resolve(part)
            require(Files.isDirectory(current, NOFOLLOW_LINKS)) { "A workspace skill path must contain only real directories." }
        }
        // Recheck the resolved path as well as each lexical component; never cross an alias.
        require(directory.toRealPath() == directory) { "A workspace skill path must stay in the active workspace." }
    }

    private fun requireSameFile(
        path: Path,
        original: BasicFileAttributes,
    ) {
        val current = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        require(
            current.isRegularFile &&
                current.fileKey() == original.fileKey() &&
                current.size() == original.size() &&
                current.lastModifiedTime() == original.lastModifiedTime(),
        ) { "A workspace skill file changed while being read." }
    }
}
