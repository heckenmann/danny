/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.springframework.stereotype.Service
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Coalesced wake-up for the single directory-change dispatcher, never a queue of paths. */
@Service
class DirectoryWatchSignal {
    private val pending = ArrayBlockingQueue<Unit>(1)
    private val authorizationChanged = AtomicBoolean()

    /** Nonblocking producer call; one pending wake is enough to discover all queued changes. */
    internal fun raise() {
        pending.offer(Unit)
    }

    /** Wake subscribers after an authority change, even when no filesystem event remains. */
    internal fun invalidateSubscribers() {
        authorizationChanged.set(true)
        raise()
    }

    /** Collapse concurrent revocations into one bounded authorization pass. */
    internal fun takeAuthorizationChange(): Boolean = authorizationChanged.getAndSet(false)

    /** Consume one wake without periodic filesystem polling. */
    internal fun await(waitMillis: Long): Boolean {
        require(waitMillis in 0..30_000)
        return pending.poll(waitMillis, TimeUnit.MILLISECONDS) != null
    }
}
