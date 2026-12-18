/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.codexdirect

import kotlinx.serialization.Serializable
import java.nio.file.Path

/** Server-owned location supplied by application bootstrap, never by a provider profile. */
data class DirectCredentialDirectory(
    /** Directory under the server's control where credentials are stored. */
    val path: Path,
)

/** Validated OAuth account record; deliberately excludes token values from diagnostic strings. */
@Serializable
internal data class DirectOAuthCredentials(
    /** Provider profile to which this account record is bound. */
    val profileId: String,
    /** OAuth client identifier used to authorize the session. */
    val clientId: String,
    /** Validated subject claim identifying the signed-in account. */
    val subject: String,
    /** Validated issuer for the account identity. */
    val issuer: String,
    /** Short-lived credential used for authenticated provider requests. */
    val accessToken: String,
    /** Credential used to renew the provider session without signing in again. */
    val refreshToken: String,
    /** Identity token returned during authorization; omitted from diagnostics. */
    val idToken: String,
    /** Access-token expiration as Unix epoch seconds. */
    val expiresAtEpochSeconds: Long,
    /** OAuth permissions granted to this session. */
    val scopes: Set<String>,
    /** Credential record generation used to distinguish updates. */
    val generation: Long = 0,
) {
    override fun toString(): String = "DirectOAuthCredentials(redacted)"
}
