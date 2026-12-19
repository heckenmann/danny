/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.provider

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import reactor.core.publisher.Mono

/** Persisted catalog snapshot used by database-conditional mutations. */
@Serializable
internal data class CatalogState(
    /** Version of the persisted catalog schema. */
    val version: Int = 1,
    /** Provider profile selected as active in the stored catalog. */
    val activeProviderId: String = "ollama",
    /** Model selected under the active provider, empty when none is selected. */
    val activeModelId: String = "",
    /** Provider profiles persisted in this catalog snapshot. */
    val providers: List<ProviderProfile> = emptyList(),
    /** Provider-qualified model assignments keyed by task capability. */
    val taskModelAssignments: Map<String, CatalogModelSelection> = emptyMap(),
)

/** Provider-qualified model selected for one application-wide task capability. */
@Serializable
internal data class CatalogModelSelection(
    /** Provider profile selected for the task capability. */
    val providerId: String,
    /** Model selected within that provider profile. */
    val modelId: String,
    /** Whether the stored assignment has been confirmed. */
    val confirmed: Boolean = false,
)

/** Recomputes mutations against fresh database state after a compare-and-set conflict. */
@org.springframework.stereotype.Service
class ProviderCatalogPersistence(
    private val preferences: ProviderPreferenceStore,
) {
    private val json = Json { ignoreUnknownKeys = true }

    internal fun load(): CatalogState = decode(preferences.getPreference(KEY_CATALOG))

    internal fun loadReactive(): Mono<CatalogState> =
        preferences.getPreferenceReactive(KEY_CATALOG).map(::decode).defaultIfEmpty(CatalogState())

    internal fun mutate(transform: (CatalogState) -> CatalogState): CatalogState = requireNotNull(mutateReactive(transform).block())

    internal fun mutateReactive(transform: (CatalogState) -> CatalogState): Mono<CatalogState> = attempt(transform, 16)

    private fun attempt(
        transform: (CatalogState) -> CatalogState,
        remaining: Int,
    ): Mono<CatalogState> =
        Mono.defer {
            preferences
                .getPreferenceReactive(KEY_CATALOG)
                .map { java.util.Optional.of(it) }
                .defaultIfEmpty(java.util.Optional.empty())
                .flatMap { value ->
                    val encoded = value.orElse(null)
                    val current = decode(encoded)
                    val next = transform(current)
                    if (encoded != null && next == current) return@flatMap Mono.just(current)
                    preferences
                        .compareAndSetPreferenceReactive(KEY_CATALOG, encoded, json.encodeToString(next))
                        .flatMap { updated ->
                            when {
                                updated -> Mono.just(next)
                                remaining > 1 -> attempt(transform, remaining - 1)
                                else -> Mono.error(IllegalStateException("Provider catalog changed concurrently; retry the operation"))
                            }
                        }
                }
        }

    private fun decode(encoded: String?): CatalogState =
        encoded?.let { runCatching { json.decodeFromString<CatalogState>(it) }.getOrNull() } ?: CatalogState()

    private companion object {
        const val KEY_CATALOG = "llm.provider.catalog.v1"
    }
}
