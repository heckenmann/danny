/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.codexdirect

import de.heckenmann.danny.agent.provider.ProviderAuthorizationResult
import de.heckenmann.danny.agent.provider.ProviderAuthorizationTarget
import reactor.core.Disposable
import reactor.core.publisher.Sinks
import reactor.netty.DisposableServer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Request-scoped lifecycle; never persisted or attached to ordinary conversation messages. */
internal data class DirectSignInTransaction(
    /** Internal identifier for this sign-in attempt. */
    val id: String,
    /** Opaque reference used to find the pending sign-in. */
    val reference: String,
    /** Authorization attempt state needed to complete sign-in. */
    val attempt: DirectOAuthAttempt,
    /** Temporary local listener that receives the authorization callback. */
    val server: DisposableServer,
    /** Provider authorization target selected when sign-in began. */
    val target: ProviderAuthorizationTarget,
    /** Whether the sign-in belongs to a staged provider authorization. */
    val staged: Boolean,
    /** Single outcome delivered to the caller that initiated sign-in. */
    val result: Sinks.One<ProviderAuthorizationResult> = Sinks.one(),
    /** Atomic flag recording whether the sign-in has been accepted. */
    val accepted: AtomicBoolean = AtomicBoolean(),
    /** Whether the listener and deadline are still active. */
    val active: AtomicBoolean = AtomicBoolean(true),
    /** Atomic claim preventing more than one handler from taking the attempt. */
    val claimed: AtomicBoolean = AtomicBoolean(),
    /** Scheduled deadline handle disposed when the attempt closes. */
    val timeout: AtomicReference<Disposable> = AtomicReference(),
) {
    /** Disposes listener and deadline exactly once, independently from callback outcome. */
    fun close() {
        if (active.compareAndSet(true, false)) {
            timeout.getAndSet(null)?.dispose()
            server.dispose()
        }
    }

    override fun toString(): String = "DirectSignInTransaction(redacted)"
}
