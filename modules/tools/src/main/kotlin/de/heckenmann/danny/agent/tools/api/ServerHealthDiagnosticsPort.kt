/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.api

import reactor.core.publisher.Mono

/** Bounded health summary for core Danny server subsystems. */
data class ServerHealthDiagnostic(
    /** Overall status: healthy, degraded, or unavailable. */
    val status: String,
    /** Database subsystem status. */
    val database: String,
    /** Active provider subsystem status. */
    val provider: String,
    /** Effective configuration status. */
    val configuration: String,
    /** Stable, non-sensitive reasons for database status. */
    val databaseReasons: List<String> = emptyList(),
    /** Stable, non-sensitive reasons for provider status. */
    val providerReasons: List<String> = emptyList(),
    /** Stable, non-sensitive reasons for configuration status. */
    val configurationReasons: List<String> = emptyList(),
)

/** Aggregates safe health signals from the core server subsystems. */
fun interface ServerHealthDiagnosticsPort {
    /** Probes database, provider connectivity, and effective configuration. */
    fun snapshot(): Mono<ServerHealthDiagnostic>
}
