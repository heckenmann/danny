/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.agent.javascript.JavaScriptWorkspaceDeleteResult
import de.heckenmann.danny.agent.javascript.JavaScriptWorkspaceReadLimitExceededException
import de.heckenmann.danny.agent.javascript.JavaScriptWorkspaceReadResult
import de.heckenmann.danny.agent.javascript.JavaScriptWorkspaceWriteResult
import de.heckenmann.danny.agent.javascript.JavaScriptWorkspaceWriter
import org.springframework.stereotype.Service
import java.nio.charset.StandardCharsets

/** Delegates JavaScript workspace operations to the managed server-side file API. */
@Service
class WorkspaceJavaScriptWriter(
    private val workspaceFiles: WorkspaceFileService,
) : JavaScriptWorkspaceWriter {
    /** Creates a generated text file; intentional replacement uses the workspace file tool. */
    override fun write(
        relativePath: String,
        content: String,
    ): JavaScriptWorkspaceWriteResult =
        workspaceFiles.writeText(relativePath, content).let { record ->
            JavaScriptWorkspaceWriteResult(record.relativePath, record.sizeBytes, record.mimeType)
        }

    /** Reads a bounded registered workspace file through the managed workspace boundary. */
    override fun read(
        relativePath: String,
        maxBytes: Long,
    ): JavaScriptWorkspaceReadResult {
        require(maxBytes > 0) { "Workspace read limit must be positive" }
        val record = workspaceFiles.requireFileWithoutContent(null, relativePath)
        val bytes =
            try {
                workspaceFiles.readBytes(record, maxBytes)
            } catch (_: IllegalArgumentException) {
                throw JavaScriptWorkspaceReadLimitExceededException()
            }
        return JavaScriptWorkspaceReadResult(record.relativePath, bytes.toString(StandardCharsets.UTF_8), bytes.size.toLong())
    }

    /** Deletes one registered workspace file through the managed workspace boundary. */
    override fun delete(relativePath: String): JavaScriptWorkspaceDeleteResult {
        val record = workspaceFiles.requireFile(null, relativePath)
        return JavaScriptWorkspaceDeleteResult(record.relativePath, workspaceFiles.deleteFile(record.id))
    }
}
