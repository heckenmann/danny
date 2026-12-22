/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

/** Authoritative read-only listing of a user-selected granted directory. */
fun interface GrantedDirectoryBrowserPort {
    /** Treat the empty relative directory as the grant root. */
    fun listGrantedDirectory(
        grantId: String,
        relativeDirectory: String,
    ): List<GrantedDirectoryBrowserEntry>
}

/** Entry metadata safe for a local desktop listing; never includes an absolute root. */
data class GrantedDirectoryBrowserEntry(
    /** Canonical path relative to the selected grant. */
    val relativePath: String,
    /** Whether the entry can be navigated as a directory. */
    val directory: Boolean,
    /** Known length in bytes for files only. */
    val sizeBytes: Long?,
)
