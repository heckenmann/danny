/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.DirectoryChangeEvent
import java.io.Closeable
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

/** Serializes one stream's ready and data notifications without queuing a task for every event. */
internal class DirectoryWatchDrain(
    private val subscription: DirectoryWatchSubscription,
    private val executor: Executor,
    private val isReady: () -> Boolean,
    private val send: (List<DirectoryChangeEvent>) -> Unit,
    private val finish: (Exception?) -> Unit,
) : Closeable {
    private var running = false
    private var requested = false
    private var closed = false

    /** Wake the stream after registration, response readiness or an accepted change batch. */
    fun requestDrain() {
        synchronized(this) {
            if (closed) return
            requested = true
            if (running) return
            running = true
        }
        try {
            executor.execute(::drain)
        } catch (failure: RejectedExecutionException) {
            terminate(failure)
        }
    }

    private fun drain() {
        try {
            while (claimRequest()) {
                if (!subscription.validateAccess()) {
                    terminate(null)
                    return
                }
                drainWhileReady()
            }
        } catch (failure: Exception) {
            terminate(failure)
        }
    }

    private fun drainWhileReady() {
        while (!isClosed() && isReady()) {
            val events = subscription.poll()
            if (events.isEmpty()) {
                if (subscription.isClosed()) terminate(null)
                break
            }
            if (!isClosed()) send(events)
        }
    }

    @Synchronized
    private fun claimRequest(): Boolean {
        if (closed || !requested) {
            running = false
            return false
        }
        requested = false
        return true
    }

    @Synchronized
    private fun isClosed(): Boolean = closed

    /** Cancellation discards buffered notifications without calling the transport's finish callback. */
    override fun close() {
        if (markClosed()) subscription.close()
    }

    private fun terminate(failure: Exception?) {
        if (markClosed()) {
            subscription.close()
            finish(failure)
        }
    }

    @Synchronized
    private fun markClosed(): Boolean {
        if (closed) return false
        closed = true
        requested = false
        return true
    }
}
