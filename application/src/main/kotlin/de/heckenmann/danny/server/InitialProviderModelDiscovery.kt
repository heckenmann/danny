/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.agent.LLMProvider
import de.heckenmann.danny.agent.provider.ProviderCatalogService
import de.heckenmann.danny.agent.provider.ProviderProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactor.awaitSingleOrNull
import kotlinx.coroutines.withTimeout
import org.springframework.stereotype.Component
import java.time.Duration

/** Loads a newly committed empty model catalog without keeping the settings panel open. */
@Component
class InitialProviderModelDiscovery(
    private val catalog: ProviderCatalogService,
    private val provider: LLMProvider,
    private val applicationScope: CoroutineScope,
) {
    /** Starts one bounded attempt using the authoritative saved provider. */
    fun schedule(profile: ProviderProfile) {
        applicationScope.launch(Dispatchers.IO) {
            try {
                val discovered =
                    withTimeout(Duration.ofSeconds(30).toMillis()) {
                        provider.getModelConfigsReactive(profile).awaitSingleOrNull().orEmpty()
                    }
                catalog.populateEmptyModelCatalog(profile, discovered)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The profile remains saved. Settings shows the empty catalog and manual refresh.
            }
        }
    }
}
