/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.DirectoryGrantStore
import de.heckenmann.danny.protocol.DirectoryChangeEvent
import de.heckenmann.danny.protocol.DirectoryGrantOrigin
import jakarta.annotation.PreDestroy
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service
import java.nio.file.Path

/** Ties server-owned observation to the lifetime of persisted, explicitly granted roots. */
@Service
class ServerDirectoryWatchLifecycle(
    private val store: DirectoryGrantStore,
    private val protectedDirectories: DannyProtectedDirectoryPolicy,
    private val signal: DirectoryWatchSignal? = null,
) {
    private val handoff = DirectoryWatchHandoff(signal = signal)
    private val workers = ServerDirectoryWatchWorkers(handoff)
    private val observed = mutableMapOf<String, DirectoryWatchHandoff.Generation>()

    /** Restore watchers for persisted SERVER grants when the database is ready. */
    @EventListener(ApplicationReadyEvent::class)
    fun restore() {
        store.listDirectoryGrants().filter { it.origin == DirectoryGrantOrigin.SERVER.name }.forEach { start(it.id) }
    }

    /** Call only after persistence has succeeded. Recheck the record to handle concurrent revocation. */
    @Synchronized
    internal fun start(id: String) {
        if (id in observed) return
        val root = store.getDirectoryGrant(id)?.takeIf { it.origin == DirectoryGrantOrigin.SERVER.name }?.canonicalRoot ?: return
        val path = Path.of(root)
        val generation = workers.start(id, path, validateRoot = protectedDirectories::requireGrantable) { true }
        if (generation != null) observed[id] = generation
    }

    /** Invalidate pending batches after a persisted server grant is revoked. */
    @Synchronized
    internal fun stop(id: String) {
        if (observed.remove(id) != null) signal?.invalidateSubscribers()
        workers.stop(id)
    }

    /** Dispatcher-only: reread persisted authority before consuming detached events. */
    @Synchronized
    internal fun drain(id: String): List<DirectoryChangeEvent> {
        val generation = observed[id] ?: return emptyList()
        if (store.getDirectoryGrant(id)?.origin != DirectoryGrantOrigin.SERVER.name) {
            stop(id)
            return emptyList()
        }
        return handoff.drain(generation)
    }

    /** Capture the exact server-watch generation along with the detached events. */
    @Synchronized
    internal fun takeDelivery(id: String): DirectoryWatchDelivery? {
        val generation = observed[id] ?: return null
        val events = drain(id)
        if (events.isEmpty()) return null
        return DirectoryWatchDelivery(id, events) { isCurrent(id, generation) }
    }

    @Synchronized
    private fun isCurrent(
        id: String,
        generation: DirectoryWatchHandoff.Generation,
    ): Boolean = observed[id] === generation && store.getDirectoryGrant(id)?.origin == DirectoryGrantOrigin.SERVER.name

    /** Capture authority for the exact existing server watch, never a later regrant. */
    @Synchronized
    internal fun captureSubscriber(grantId: String): (() -> Boolean)? {
        val generation = observed[grantId] ?: return null
        return { isCurrent(grantId, generation) }
    }

    /** Grants that were dirtied since the last dispatch pass. */
    internal fun pendingGrantIds(): List<String> = handoff.pendingGrantIds()

    /** Cancel server watches before application resources shut down. */
    @PreDestroy
    @Synchronized
    fun shutdown() {
        observed.clear()
        workers.close()
    }
}
