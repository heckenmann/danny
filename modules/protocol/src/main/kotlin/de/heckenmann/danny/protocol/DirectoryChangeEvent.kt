/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

/** Effective kind of a grant-scoped change, not a replay of every native event. */
enum class DirectoryChangeKind { CREATED, MODIFIED, DELETED, OVERFLOW }

/** Synchronization signal; receiving it does not confer access to the named path. */
data class DirectoryChangeEvent(
    /** Opaque ID of the grant whose state may have changed. */
    val grantId: String,
    /** Canonical slash-separated relative path, or null for a full grant reconciliation. */
    val relativePath: String?,
    /** Effective change to reconcile against the current authorized state. */
    val kind: DirectoryChangeKind,
) {
    init {
        require(grantId.isNotBlank()) { "A grant ID is required" }
        require((relativePath == null) == (kind == DirectoryChangeKind.OVERFLOW)) { "Only overflow has no relative path" }
        require(relativePath == null || isNormalizedDirectoryChangePath(relativePath)) { "Invalid grant-relative change path" }
    }
}

/** Checks the transport representation without relying on the receiver's native path semantics. */
fun isNormalizedDirectoryChangePath(path: String): Boolean =
    path.length in 1..4096 &&
        path.none { it.isISOControl() || it == '\\' || it == ':' } &&
        path.split('/').none { it.isEmpty() || it == "." || it == ".." }
