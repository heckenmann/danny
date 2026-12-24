/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.DirectoryGrantStore
import de.heckenmann.danny.protocol.ClientDirectoryCapabilityRegistration
import de.heckenmann.danny.protocol.ClientDirectoryFileAccess
import de.heckenmann.danny.protocol.DirectoryChangeEvent
import de.heckenmann.danny.protocol.DirectoryGrantOrigin
import org.springframework.stereotype.Service

/** Accepts an owner's changes without access to the owner's native filesystem path. */
@Service
internal class ClientDirectoryWatchIngress(
    private val store: DirectoryGrantStore,
    private val registry: ClientDirectoryCapabilityRegistry,
    private val signal: DirectoryWatchSignal? = null,
) {
    private val handoff = DirectoryWatchHandoff(signal = signal)
    private val active = mutableMapOf<String, Publisher>()

    /**
     * Called by the authenticated connection adapter using its own registered access object.
     * Neither a wire-provided client ID nor a copied capability descriptor is authority.
     */
    @Synchronized
    fun open(
        registration: ClientDirectoryCapabilityRegistration,
        connectionAccess: ClientDirectoryFileAccess,
    ): Publisher? {
        val live = registry.captureWatchAuthority(registration, connectionAccess) ?: return null
        if (!isOwned(registration) || !live()) return null
        active.values.filterNot { it.isConnectionLive() }.forEach(::close)
        val generation = handoff.bind(registration.grantId) ?: return null
        return Publisher(registration, generation, live).also { active[registration.grantId] = it }
    }

    /** Reject detached publishers before accepting any path detail. */
    @Synchronized
    fun offer(
        publisher: Publisher,
        events: List<DirectoryChangeEvent>,
    ): Boolean = if (validate(publisher)) handoff.offer(publisher.generation, events) else false

    /** Dispatcher-only: an owner receives no changes after revocation or replacement. */
    @Synchronized
    fun drain(grantId: String): List<DirectoryChangeEvent> {
        val publisher = active[grantId] ?: return emptyList()
        return if (validate(publisher)) handoff.drain(publisher.generation) else emptyList()
    }

    /** Capture the exact client publisher, not a descriptor that might be reused. */
    @Synchronized
    fun takeDelivery(grantId: String): DirectoryWatchDelivery? {
        val publisher = active[grantId] ?: return null
        val events = drain(grantId)
        if (events.isEmpty()) return null
        return DirectoryWatchDelivery(grantId, events) { isCurrent(publisher) }
    }

    @Synchronized
    private fun isCurrent(publisher: Publisher): Boolean = validate(publisher)

    /** Bind a desktop listener to the active client publisher and its connection. */
    @Synchronized
    fun captureSubscriber(grantId: String): (() -> Boolean)? {
        val publisher = active[grantId] ?: return null
        return { isCurrent(publisher) }
    }

    /** Grants that were dirtied since the last dispatch pass. */
    fun pendingGrantIds(): List<String> = handoff.pendingGrantIds()

    /** Close only this exact publisher, without disturbing a replacement. */
    @Synchronized
    fun close(publisher: Publisher) {
        if (active[publisher.registration.grantId] === publisher) {
            active.remove(publisher.registration.grantId)
            handoff.unbind(publisher.generation)
            signal?.invalidateSubscribers()
        }
    }

    private fun validate(publisher: Publisher): Boolean {
        if (active[publisher.registration.grantId] !== publisher) return false
        if (isOwned(publisher.registration) && publisher.isConnectionLive()) return true
        close(publisher)
        return false
    }

    private fun isOwned(registration: ClientDirectoryCapabilityRegistration): Boolean =
        store.getDirectoryGrant(registration.grantId)?.let {
            it.origin == DirectoryGrantOrigin.CLIENT.name && it.ownerClientId == registration.clientId
        } == true

    /** Opaque in-process handle retained by the authenticated adapter until it disconnects. */
    class Publisher internal constructor(
        internal val registration: ClientDirectoryCapabilityRegistration,
        internal val generation: DirectoryWatchHandoff.Generation,
        internal val isConnectionLive: () -> Boolean,
    )
}
