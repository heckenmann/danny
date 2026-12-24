/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.DirectoryChangeEvent
import java.io.Closeable

/** Routes detached change batches to bounded, independent mailboxes for authorized listeners. */
internal class DirectoryWatchSubscriptions(
    private val maximumSubscribers: Int = 128,
    private val maximumPerGrant: Int = 8,
) {
    private val byGrant = mutableMapOf<String, MutableSet<DirectoryWatchSubscription>>()
    private var count = 0

    init {
        require(maximumSubscribers > 0 && maximumPerGrant > 0) { "Invalid directory subscriber limits" }
    }

    /** Returns null for a denied scope or a full registry. No user callbacks run under its lock. */
    fun subscribe(
        grantId: String,
        stillAuthorized: () -> Boolean,
    ): DirectoryWatchSubscription? {
        if (grantId.isBlank() || !stillAuthorized()) return null
        return synchronized(this) {
            if (count >= maximumSubscribers || (byGrant[grantId]?.size ?: 0) >= maximumPerGrant) {
                return@synchronized null
            }
            val subscription = DirectoryWatchSubscription(DirectoryWatchMailbox(grantId, stillAuthorized)) { unsubscribe(grantId, it) }
            byGrant.getOrPut(grantId, ::mutableSetOf).add(subscription)
            count++
            subscription
        }
    }

    /** Returns accepted listeners so a transport can schedule their serialized drains. */
    fun publish(delivery: DirectoryWatchDelivery): List<DirectoryWatchSubscription> {
        val listeners = synchronized(this) { byGrant[delivery.grantId]?.toList().orEmpty() }
        return listeners.filter { it.offer(delivery) }
    }

    @Synchronized
    private fun unsubscribe(
        grantId: String,
        subscription: DirectoryWatchSubscription,
    ) {
        val listeners = byGrant[grantId] ?: return
        if (!listeners.remove(subscription)) return
        count--
        if (listeners.isEmpty()) byGrant.remove(grantId)
    }
}

/** A single listener's queue; callers serialize polls and close it when the stream ends. */
internal class DirectoryWatchSubscription(
    private val mailbox: DirectoryWatchMailbox,
    private val unsubscribe: (DirectoryWatchSubscription) -> Unit,
) : Closeable {
    /** Queues a matching batch without invoking downstream transport code. */
    fun offer(delivery: DirectoryWatchDelivery): Boolean = mailbox.offer(delivery)

    /** Polls live events and releases the registry slot if authorization has ended. */
    fun poll(): List<DirectoryChangeEvent> =
        mailbox.poll().also {
            if (mailbox.isClosed()) close()
        }

    /** Revalidate a live subscriber and release its slot even when the stream is not ready. */
    fun validateAccess(): Boolean = mailbox.validateAccess().also { if (!it) close() }

    /** Whether the subscriber has cancelled or lost access. */
    fun isClosed(): Boolean = mailbox.isClosed()

    /** Discards queued data and releases the listener slot; safe to call more than once. */
    override fun close() {
        mailbox.close()
        unsubscribe(this)
    }
}
