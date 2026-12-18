/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.provider

import reactor.core.publisher.Mono

/** Browser authorization instructions; URLs may contain identity hints and must not be logged. */
data class ProviderAuthorizationSession(
    /** Identifier used to await or cancel this authorization session. */
    val id: String,
    /** Browser URL that begins authorization; do not include it in diagnostics. */
    val authorizationUrl: String,
) {
    override fun toString(): String = "ProviderAuthorizationSession(redacted)"
}

/** Safe result of authorizing a server-owned registration, containing no tokens. */
data class ProviderAuthorizationResult(
    /** Opaque reference to the stored credential, not an access token. */
    val credentialReference: String,
    /** Account label shown to the user after authorization. */
    val accountLabel: String,
)

/** Server-owned authentication lifecycle for the direct Codex provider. */
interface DirectProviderAuthorization {
    /** Starts a one-use browser authorization attempt for an explicitly selected OAuth profile. */
    fun begin(
        profile: ProviderProfile,
        staged: Boolean = false,
    ): Mono<ProviderAuthorizationSession>

    /** Saves a staged registration and attaches it through the catalog mutation. */
    fun saveStaged(
        profile: ProviderProfile,
        persistedProfileId: String = profile.id,
        attach: (ProviderProfile?) -> Mono<Void>,
    ): Mono<Void>

    /** Awaits a validated result; cancelling the subscription cancels the corresponding attempt. */
    fun await(sessionId: String): Mono<ProviderAuthorizationResult>

    /** Cancels one outstanding attempt and disposes its callback listener. */
    fun cancel(sessionId: String): Mono<Void>

    /** Revokes and clears the selected session, returning whether remote revocation was confirmed. */
    fun signOut(profile: ProviderProfile): Mono<Boolean>
}
