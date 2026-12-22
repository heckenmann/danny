/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.DirectoryChangeKind

/** Invalidations describe what to reread, not the order of native filesystem operations. */
internal sealed interface DirectoryWatchInvalidation<out P> {
    /** Reread the listed paths against the currently authorized filesystem view. */
    data class Paths<P>(
        /** Distinct paths in first-observed order and their effective changes. */
        val paths: Map<P, DirectoryChangeKind>,
    ) : DirectoryWatchInvalidation<P>

    /** Reread the grant because the complete list of changes is unknown. */
    data object Resync : DirectoryWatchInvalidation<Nothing>
}

/**
 * Bounded, fixed-window invalidations for one watch generation.
 * Caller confines it to the watcher loop and supplies a monotonic clock and authorized path keys.
 */
internal class DirectoryWatchWindow<P : Any>(
    private val delayNanos: Long,
    private val capacity: Int,
) {
    private val paths = LinkedHashMap<P, DirectoryChangeKind>()
    private var startedAt: Long? = null
    private var resync = false

    init {
        require(delayNanos > 0)
        require(capacity > 0)
    }

    /** Coalesce an invalidation without extending the original deadline. */
    fun record(
        path: P,
        now: Long,
        kind: DirectoryChangeKind = DirectoryChangeKind.MODIFIED,
    ) {
        require(kind != DirectoryChangeKind.OVERFLOW)
        startIfIdle(now)
        if (resync) return
        val pending = paths[path]
        if (pending == null && paths.size == capacity) {
            recordOverflow(now)
        } else {
            paths[path] = if (kind == DirectoryChangeKind.MODIFIED) pending ?: kind else kind
        }
    }

    /** Discard incomplete detail on native overflow or when local capacity is exceeded. */
    fun recordOverflow(now: Long) {
        startIfIdle(now)
        paths.clear()
        resync = true
    }

    /** Return a detached batch, or null until the original deadline is reached. */
    fun drainIfReady(now: Long): DirectoryWatchInvalidation<P>? {
        val start = startedAt ?: return null
        if (now - start < delayNanos) return null
        val batch = if (resync) DirectoryWatchInvalidation.Resync else DirectoryWatchInvalidation.Paths(paths.toMap())
        paths.clear()
        resync = false
        startedAt = null
        return batch
    }

    private fun startIfIdle(now: Long) {
        if (startedAt == null) startedAt = now
    }
}
