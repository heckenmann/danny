/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

/** Resolves managed files by persistent record ID with the existing workspace path checks. */
internal fun WorkspaceFileService.rangeSource(fileId: String): LocalFileRangeSource =
    LocalFileRangeSource {
        val record = requireFile(fileId, null)
        resolveManagedPath(record.relativePath)
    }
