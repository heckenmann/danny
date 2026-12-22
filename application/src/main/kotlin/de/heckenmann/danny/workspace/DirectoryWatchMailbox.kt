/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.DirectoryChangeEvent
import de.heckenmann.danny.protocol.DirectoryChangeKind
import java.io.Closeable

/** Bounded pending deliveries for one visible grant. The transport must serialize calls to [poll]. */
internal class DirectoryWatchMailbox(
    private val grantId: String,
    private val stillAuthorized: () -> Boolean,
    private val maximumPending: Int = 4,
) : Closeable {
    private val pending = ArrayDeque<DirectoryWatchDelivery>()
    private var initialReconcile = true
    private var overflow: DirectoryWatchDelivery? = null
    private var closed = false

    init {
        require(grantId.isNotBlank() && maximumPending > 0) { "Invalid directory subscription scope" }
    }

    /** Enqueues a detached delivery; no transport or authorization callbacks run inside this lock. */
    @Synchronized
    fun offer(delivery: DirectoryWatchDelivery): Boolean {
        if (closed || delivery.grantId != grantId) return false
        if (overflow != null || pending.size == maximumPending) {
            pending.clear()
            // Keep the latest authority and revalidate it before emitting even a pathless overflow.
            overflow = delivery
        } else {
            pending.addLast(delivery)
        }
        return true
    }

    /** Recheck authority even when backpressure prevents polling for changes. */
    fun validateAccess(): Boolean {
        if (isClosed()) return false
        if (stillAuthorized()) return !isClosed()
        close()
        return false
    }

    /** Returns the next live events or an empty result if nothing authorized can be delivered. */
    fun poll(): List<DirectoryChangeEvent> {
        if (!validateAccess()) return emptyList()
        while (true) {
            val item = take() ?: return emptyList()
            val events = item.delivery?.currentEvents()
            if (events != null && events.isEmpty()) continue
            if (!stillAuthorized()) {
                close()
                return emptyList()
            }
            if (isClosed()) return emptyList()
            return if (item.reconcile) listOf(DirectoryChangeEvent(grantId, null, DirectoryChangeKind.OVERFLOW)) else events.orEmpty()
        }
    }

    @Synchronized
    override fun close() {
        closed = true
        pending.clear()
        overflow = null
        initialReconcile = false
    }

    /** Whether cancellation or revocation has discarded the queued detail. */
    @Synchronized
    fun isClosed(): Boolean = closed

    @Synchronized
    private fun take(): Pending? {
        if (closed) return null
        if (initialReconcile) {
            initialReconcile = false
            return Pending(null, reconcile = true)
        }
        overflow?.let {
            overflow = null
            return Pending(it, reconcile = true)
        }
        return pending.removeFirstOrNull()?.let { Pending(it, reconcile = false) }
    }

    /** Queue entry claimed for serialized delivery. */
    private data class Pending(
        /** Authorized event batch, absent for the initial reconciliation. */
        val delivery: DirectoryWatchDelivery?,
        /** Whether the consumer must rebuild the visible listing. */
        val reconcile: Boolean,
    )
}
