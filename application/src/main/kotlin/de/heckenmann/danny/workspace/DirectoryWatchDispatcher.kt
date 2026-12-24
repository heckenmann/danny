/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.springframework.stereotype.Service

/** Drains owner queues on one off-UI dispatcher, rechecking persisted access on delivery. */
@Service
internal class DirectoryWatchDispatcher(
    private val signal: DirectoryWatchSignal,
    private val server: ServerDirectoryWatchLifecycle,
    private val client: ClientDirectoryWatchIngress,
) {
    /** Resolve the active watch; the returned validator cannot transfer to a replacement. */
    fun captureSubscriber(grantId: String): (() -> Boolean)? = server.captureSubscriber(grantId) ?: client.captureSubscriber(grantId)

    /** Revocations are signalled independently of queued filesystem detail. */
    fun takeAuthorizationChange(): Boolean = signal.takeAuthorizationChange()

    /** Call from one dispatcher only; transports should fan out the resulting detached batch. */
    fun awaitBatch(waitMillis: Long): List<DirectoryWatchDelivery> {
        if (!signal.await(waitMillis)) return emptyList()
        return server.pendingGrantIds().mapNotNull(server::takeDelivery) + client.pendingGrantIds().mapNotNull(client::takeDelivery)
    }
}
