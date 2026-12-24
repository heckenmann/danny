/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.DIRECTORY_WATCH_BATCH_LIMIT
import de.heckenmann.danny.protocol.DirectoryChangeEvent
import de.heckenmann.danny.protocol.DirectoryChangeKind

/** Bounded handoff to one downstream dispatcher; native watchers never call consumers inline. */
internal class DirectoryWatchHandoff(
    private val grantLimit: Int = 32,
    private val pathLimit: Int = DIRECTORY_WATCH_BATCH_LIMIT,
    private val signal: DirectoryWatchSignal? = null,
) {
    private val current = mutableMapOf<String, PendingGrant>()

    init {
        require(grantLimit > 0 && pathLimit > 0)
    }

    /** In-process identity for exactly one live generation, never sent over the wire. */
    class Generation internal constructor(
        /** Opaque ID identifying the grant, not proof of ownership. */
        val grantId: String,
    )

    /** Bind only after the owner has authorized this grant; null means the handoff is full. */
    @Synchronized
    fun bind(
        grantId: String,
        initialReconcile: Boolean = true,
    ): Generation? {
        require(grantId.isNotBlank())
        if (grantId !in current && current.size == grantLimit) return null
        return Generation(grantId).also {
            current[grantId] = PendingGrant(it, initialReconcile)
            if (initialReconcile) signal?.raise()
        }
    }

    /** Accept only batches scoped to the currently bound generation. */
    @Synchronized
    fun offer(
        generation: Generation,
        events: List<DirectoryChangeEvent>,
    ): Boolean {
        val grant = live(generation) ?: return false
        if (events.size > pathLimit) {
            grant.requireResync()
            signal?.raise()
            return false
        }
        if (events.any { it.grantId != generation.grantId }) return false
        for (event in events) {
            if (grant.resync) break
            val path = event.relativePath
            if (path == null || (path !in grant.paths && grant.paths.size == pathLimit)) {
                grant.requireResync()
            } else {
                val previous = grant.paths[path]
                grant.paths[path] =
                    if (event.kind == DirectoryChangeKind.MODIFIED) previous ?: event.kind else event.kind
            }
        }
        if (events.isNotEmpty()) signal?.raise()
        return true
    }

    /** Discard stale detail and request an authoritative refresh for the live generation. */
    @Synchronized
    fun requireResync(generation: Generation) {
        val grant = live(generation) ?: return
        grant.requireResync()
        signal?.raise()
    }

    /** Snapshot only dirty grants; consumers still recheck live access when draining. */
    @Synchronized
    fun pendingGrantIds(): List<String> = current.filterValues { it.resync || it.paths.isNotEmpty() }.keys.toList()

    /** Take one detached batch; the dispatcher still checks generation and access before using it. */
    @Synchronized
    fun drain(generation: Generation): List<DirectoryChangeEvent> {
        val grant = live(generation) ?: return emptyList()
        if (grant.resync) {
            grant.resync = false
            return listOf(DirectoryChangeEvent(generation.grantId, null, DirectoryChangeKind.OVERFLOW))
        }
        return grant.paths
            .map { (path, kind) -> DirectoryChangeEvent(generation.grantId, path, kind) }
            .also { grant.paths.clear() }
    }

    /** Reject detached work after a disconnect or a rebind. */
    @Synchronized
    fun isCurrent(generation: Generation): Boolean = live(generation) != null

    /** Stop only the matching generation; late cleanup cannot stop a replacement. */
    @Synchronized
    fun unbind(generation: Generation) {
        if (live(generation) != null) current.remove(generation.grantId)
    }

    private fun live(generation: Generation): PendingGrant? = current[generation.grantId]?.takeIf { it.generation === generation }

    private class PendingGrant(
        val generation: Generation,
        initialReconcile: Boolean,
    ) {
        val paths = LinkedHashMap<String, DirectoryChangeKind>()
        var resync: Boolean = initialReconcile

        fun requireResync() {
            paths.clear()
            resync = true
        }
    }
}
