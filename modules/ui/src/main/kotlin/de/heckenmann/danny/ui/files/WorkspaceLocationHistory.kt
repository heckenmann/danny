/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

/** One folder visit with the user's active search. */
private data class WorkspaceVisit(
    /** Workspace-relative folder. */
    val path: String,
    /** Search input for this visit. */
    val query: String = "",
    /** Whether the search spans all folders. */
    val recursive: Boolean = false,
)

private const val MAX_WORKSPACE_HISTORY = 64

/** Bounded back/forward history for the selected relative workspace locations. */
internal class WorkspaceLocationHistory private constructor(
    private val entries: List<WorkspaceVisit>,
    private val index: Int,
) {
    constructor() : this(listOf(WorkspaceVisit("")), 0)

    /** Currently displayed folder, with the empty path representing the root. */
    val current: String get() = entries[index].path
    val query get() = entries[index].query
    val recursive get() = entries[index].recursive

    fun search(
        query: String,
        recursive: Boolean,
    ) = WorkspaceLocationHistory(
        entries.toMutableList().apply {
            set(index, WorkspaceVisit(current, query, recursive))
        },
        index,
    )

    /** Whether the browser has a previously visited location. */
    val canGoBack: Boolean get() = index > 0

    /** Whether a forward visit remains after stepping back. */
    val canGoForward: Boolean get() = index < entries.lastIndex

    /** Starts a new visit and discards any forward branch. */
    fun open(path: String): WorkspaceLocationHistory {
        if (path == current && query.isEmpty()) return this
        val updated = (entries.take(index + 1) + WorkspaceVisit(path)).takeLast(MAX_WORKSPACE_HISTORY)
        return WorkspaceLocationHistory(updated, updated.lastIndex)
    }

    /** Steps back without appending a visit. */
    fun back(): WorkspaceLocationHistory = if (canGoBack) WorkspaceLocationHistory(entries, index - 1) else this

    /** Steps forward without appending a visit. */
    fun forward(): WorkspaceLocationHistory = if (canGoForward) WorkspaceLocationHistory(entries, index + 1) else this
}
