/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

private const val MAX_WORKSPACE_HISTORY = 64

/** Bounded back/forward history for the selected relative workspace locations. */
internal class WorkspaceLocationHistory private constructor(
    private val entries: List<String>,
    private val index: Int,
) {
    constructor() : this(listOf(""), 0)

    /** Currently displayed folder, with the empty path representing the root. */
    val current: String get() = entries[index]

    /** Whether the browser has a previously visited location. */
    val canGoBack: Boolean get() = index > 0

    /** Whether a forward visit remains after stepping back. */
    val canGoForward: Boolean get() = index < entries.lastIndex

    /** Starts a new visit and discards any forward branch. */
    fun open(path: String): WorkspaceLocationHistory {
        if (path == current) return this
        val updated = (entries.take(index + 1) + path).takeLast(MAX_WORKSPACE_HISTORY)
        return WorkspaceLocationHistory(updated, updated.lastIndex)
    }

    /** Steps back without appending a visit. */
    fun back(): WorkspaceLocationHistory = if (canGoBack) WorkspaceLocationHistory(entries, index - 1) else this

    /** Steps forward without appending a visit. */
    fun forward(): WorkspaceLocationHistory = if (canGoForward) WorkspaceLocationHistory(entries, index + 1) else this
}
