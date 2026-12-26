/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.nio.file.Files
import java.nio.file.Path

/** Copies server-owned grant files and verifies the target before a move removes its source. */
internal class DirectoryGrantTransferOperations(
    private val authorizeSource: (String, String, Boolean) -> Path,
    private val authorizeTarget: (String, String) -> Path,
    private val targetRelativePath: (String, Path) -> String,
) {
    fun copy(
        sourceGrantId: String,
        sourcePath: String,
        targetGrantId: String,
        targetPath: String,
    ): String =
        copyLocalFileStaged(
            { authorizeSource(sourceGrantId, sourcePath, false) },
            { authorizeTarget(targetGrantId, targetPath) },
        ) { target, _, _ -> targetRelativePath(targetGrantId, target.toRealPath()) }

    fun move(
        sourceGrantId: String,
        sourcePath: String,
        targetGrantId: String,
        targetPath: String,
    ): String {
        checkLocalCopyCancellation()
        val source = authorizeSource(sourceGrantId, sourcePath, true)
        return copyLocalFileStaged(
            { authorizeSource(sourceGrantId, sourcePath, true).also { if (it != source) throw FileRangeSourceChanged() } },
            { authorizeTarget(targetGrantId, targetPath) },
        ) { target, _, _ ->
            val relative = targetRelativePath(targetGrantId, target.toRealPath())
            Files.delete(source)
            relative
        }
    }
}
