/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.protocol.TextFileWriteIntent
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import kotlin.io.path.name

/** Writes workspace text after the facade has supplied hardened path and metadata callbacks. */
internal class WorkspaceFileWriteOperations(
    private val workspaceRoot: () -> Path,
    private val ensureDirectory: (Path, Path) -> Unit,
    private val recordFile: (Path, String, String?) -> WorkspaceFileRecord,
    private val recordActivity: (String, String?, String?, String?, Long?) -> Unit,
) {
    /** Creates a managed text file without overwriting an existing or competing destination. */
    fun createText(
        relativePath: String,
        content: String,
        maximumBytes: Int,
    ): WorkspaceFileRecord = publishText(relativePath, content, maximumBytes, TextFileWriteIntent.CreateOnly)

    /** Publishes managed text using the same scoped path authority for both write intents. */
    fun publishText(
        relativePath: String,
        content: String,
        maximumBytes: Int,
        intent: TextFileWriteIntent,
        persist: (Path) -> WorkspaceFileRecord = ::recordText,
    ): WorkspaceFileRecord {
        val root = workspaceRoot().toRealPath()
        val path = prepareTextTarget(relativePath, root, createParents = intent == TextFileWriteIntent.CreateOnly)
        val target =
            TextWriteTarget {
                require(workspaceRoot().toRealPath() == root) { "WRITE_CONFLICT: workspace root changed" }
                require(path.parent.toRealPath() == path.parent) { "ACCESS_DENIED: symbolic link destination directory" }
                WorkspaceFilePaths.resolveWorkspacePath(relativePath, root)
            }
        return TextWritePublication(target).publish(content, maximumBytes, intent, persist)
    }

    private fun prepareTextTarget(
        relativePath: String,
        root: Path = workspaceRoot().toRealPath(),
        createParents: Boolean = true,
    ): Path {
        require(!relativePath.substringAfterLast('/').equals("SKILL.md", ignoreCase = true)) {
            "SKILL_DOCUMENT_NOT_ALLOWED: skills are stored in the database; use the skills tool instead of workspace files"
        }
        val target = WorkspaceFilePaths.resolveWorkspacePath(relativePath, root)
        val parent = requireNotNull(target.parent) { "Workspace file must have a parent directory" }
        if (createParents) {
            ensureDirectory(parent, root)
        } else {
            require(Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) { "WRITE_CONFLICT: document directory is unavailable" }
        }
        return target
    }

    private fun recordText(target: Path): WorkspaceFileRecord =
        recordFile(target, target.name, "text/plain").also {
            recordActivity("Workspace file written: ${it.relativePath}.", it.relativePath, "write", it.mimeType, it.sizeBytes)
        }
}
