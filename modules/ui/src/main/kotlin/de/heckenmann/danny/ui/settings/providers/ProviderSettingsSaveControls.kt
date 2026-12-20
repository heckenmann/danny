/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.settings.providers

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import de.heckenmann.danny.protocol.ProtocolOperationException
import de.heckenmann.danny.protocol.ProviderPort
import de.heckenmann.danny.protocol.providerCatalogConflictError
import de.heckenmann.danny.ui.components.settingsDraftActionRow
import de.heckenmann.danny.ui.components.toUiErrorMessage
import de.heckenmann.danny.ui.status.PanelStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Saves the staged provider catalog without changing its active selection. */
@Composable
internal fun ProviderSettingsSaveControls(
    port: ProviderPort,
    state: ProviderManagementState,
    dirty: Boolean,
    setupNeedsSave: Boolean,
    onReset: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    if (state.saveConflict) {
        TextButton(
            enabled = !state.busy,
            onClick = {
                state.busy = true
                scope.launch { reviewProviderChanges(port, state) }
            },
        ) { Text("Review latest provider settings") }
    }
    settingsDraftActionRow(
        dirty,
        state.busy,
        canSave = !state.saveConflict && state.modelOptions.values.all(::validModelOptions),
        saveActionLabel = if (setupNeedsSave) "Save provider settings" else "Save changes",
        onReset = onReset,
        onSave = {
            val submitted = state.draft
            val baseline = state.persisted.providers
            state.busy = true
            scope.launch {
                try {
                    val saved =
                        withContext(Dispatchers.IO) {
                            port.replaceProfiles(submitted.providers, baseline)
                        }
                    val inspectedIndex = submitted.providers.indexOfFirst { it.id == submitted.providerId }
                    val inspected = saved.providers.getOrNull(inspectedIndex)
                    state.persisted =
                        state.persisted.copy(providers = saved.providers, providerId = saved.providerId, modelId = saved.modelId)
                    state.draft =
                        state.persisted.copy(
                            providerId = inspected?.id ?: saved.providerId,
                            modelId = if (inspected == null) saved.modelId else submitted.modelId,
                        )
                    state.modelOptions.clear()
                    state.optionsDirty = false
                    state.status =
                        if (setupNeedsSave) {
                            "Step 2 of 2: Provider settings saved. Continue with ChatGPT to connect your account."
                        } else {
                            "Saved provider settings"
                        }
                    onSaved()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    state.saveConflict = (error as? ProtocolOperationException)?.error == providerCatalogConflictError
                    state.status = error.toUiErrorMessage()
                } finally {
                    state.busy = false
                }
            }
        },
    )
    PanelStatus(state.status)
}

private suspend fun reviewProviderChanges(
    port: ProviderPort,
    state: ProviderManagementState,
) {
    try {
        val current = withContext(Dispatchers.IO) { port.listProviders() }
        val baseline = state.persisted.providers.associateBy { it.id }
        val edited = state.draft.providers.associateBy { it.id }
        val latest = current.associateBy { it.id }
        val ids = latest.keys + baseline.keys + edited.keys
        val conflicting =
            ids.any { id ->
                edited[id] != baseline[id] && latest[id] != baseline[id] && edited[id] != latest[id]
            }
        if (conflicting) {
            state.status = "The same provider changed elsewhere. Your edits are still here. Review them before resetting and reapplying."
        } else {
            val merged = ids.mapNotNull { id -> if (edited[id] != baseline[id]) edited[id] else latest[id] }
            state.persisted = state.persisted.copy(providers = current)
            state.draft = state.draft.copy(providers = merged)
            state.saveConflict = false
            state.status = "Latest provider settings loaded. Review your pending edits before saving."
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        state.status = error.toUiErrorMessage()
    } finally {
        state.busy = false
    }
}
