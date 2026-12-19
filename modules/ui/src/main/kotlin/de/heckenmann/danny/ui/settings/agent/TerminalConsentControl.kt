/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.settings.agent

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import de.heckenmann.danny.protocol.TerminalConsentPort
import de.heckenmann.danny.protocol.TerminalConsentSnapshot
import de.heckenmann.danny.ui.components.PanelDropdownField
import de.heckenmann.danny.ui.components.PanelSection
import de.heckenmann.danny.ui.components.PanelSelectOption
import de.heckenmann.danny.ui.components.toUiErrorMessage
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import de.heckenmann.danny.ui.modal.ModalDialogLayout
import de.heckenmann.danny.ui.modal.modalPrimaryButton
import de.heckenmann.danny.ui.modal.modalSecondaryButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shows and confirms consent for one terminal execution host. */
@Composable
internal fun TerminalConsentControl(
    targetLabel: String,
    current: TerminalConsentSnapshot,
    saving: Boolean,
    error: String?,
    modalRequester: ComposeModalRequester,
    onChange: (String) -> Unit,
) {
    val selected =
        when {
            current.unrestricted -> "Unrestricted"
            current.enabled -> "Sandboxed"
            else -> "Disabled"
        }
    val options =
        buildList {
            add(PanelSelectOption("Disabled", "Disabled"))
            if (current.canEnable) add(PanelSelectOption("Sandboxed", "Sandboxed"))
            if (current.canEnableUnrestricted) add(PanelSelectOption("Unrestricted", "Unrestricted"))
        }
    PanelSection(targetLabel) {
        PanelDropdownField(
            label = "Access mode",
            selectedValue = selected,
            options = options,
            enabled = !saving && (options.size > 1 || current.enabled),
            onSelected = { requested ->
                if (requested != selected) {
                    when (requested) {
                        "Disabled" -> onChange(requested)
                        "Sandboxed" -> {
                            if (current.unrestricted) {
                                onChange(requested)
                            } else {
                                modalRequester.request(
                                    terminalEnableModal(targetLabel, current.executionNotice, current.directories) { onChange(requested) },
                                )
                            }
                        }
                        "Unrestricted" ->
                            modalRequester.request(
                                terminalEnableModal(
                                    targetLabel,
                                    "Unrestricted commands run without the sandbox and inherit the server account’s " +
                                        "filesystem, network, environment and Docker permissions.",
                                    emptyList(),
                                    unrestricted = true,
                                ) { onChange(requested) },
                            )
                    }
                }
            },
        )
        TerminalModeDescriptions(current)
        if (error != null) Text(error)
    }
}

@Composable
private fun TerminalModeDescriptions(current: TerminalConsentSnapshot) {
    Text("Disabled — Agents cannot execute terminal commands.", style = MaterialTheme.typography.bodyMedium)
    Text(
        "Sandboxed — Isolated filesystem, process and network access. " +
            "Writes are limited to the managed workspace or approved directory." +
            if (current.canEnable) "" else " Bubblewrap is unavailable on this server.",
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(
        "Unrestricted — Full filesystem, network, installed commands, environment and Docker access " +
            "as the server operating-system account." +
            if (current.canEnableUnrestricted) "" else " No supported shell is available on this server.",
        style = MaterialTheme.typography.bodyMedium,
    )
}

private fun terminalEnableModal(
    targetLabel: String,
    executionNotice: String,
    grants: List<String>,
    unrestricted: Boolean = false,
    onEnable: () -> Unit,
): ComposeContentModal {
    val acceptedRisks = mutableStateOf(false)
    val title = if (unrestricted) "Enable unrestricted terminal on $targetLabel?" else "Enable terminal on $targetLabel?"
    return ComposeContentModal(title, onDismiss = { acceptedRisks.value = false }) { dismiss ->
        ModalDialogLayout(
            body = {
                Text(executionNotice)
                Text(
                    "Commands can read shared files and can change or permanently delete writable files. " +
                        "Scripts and their child processes have the same access. Command output may expose sensitive data " +
                        "to the model or conversation history. " +
                        if (unrestricted) {
                            "Commands may alter the host or launch persistent processes, including through Docker."
                        } else {
                            "A sandbox flaw may expose other resources available to that account."
                        },
                )
                grants.forEach { Text(it) }
                Row(
                    modifier =
                        Modifier.fillMaxWidth().toggleable(
                            value = acceptedRisks.value,
                            role = Role.Checkbox,
                            onValueChange = { acceptedRisks.value = it },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = acceptedRisks.value, onCheckedChange = null)
                    Text("I understand and accept the risks.")
                }
            },
            footer = {
                modalSecondaryButton(label = "Cancel", onClick = dismiss)
                modalPrimaryButton(label = "Enable terminal", enabled = acceptedRisks.value) {
                    if (!acceptedRisks.value) return@modalPrimaryButton
                    dismiss()
                    onEnable()
                }
            },
        )
    }
}

/** Loads and changes terminal consent through the execution host's administration port. */
@Composable
internal fun TerminalConsentSettings(
    targetLabel: String,
    port: TerminalConsentPort,
    modalRequester: ComposeModalRequester,
) {
    var snapshot by remember(port) { mutableStateOf<TerminalConsentSnapshot?>(null) }
    var error by remember(port) { mutableStateOf<String?>(null) }
    var saving by remember(port) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(port) {
        try {
            snapshot = withContext(Dispatchers.IO) { port.snapshot() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.toUiErrorMessage()
        }
    }
    val current = snapshot
    if (current == null) {
        Text(error ?: "Loading terminal access…")
        return
    }

    fun save(change: () -> TerminalConsentSnapshot) {
        if (saving) return
        saving = true
        error = null
        scope.launch {
            try {
                snapshot = withContext(Dispatchers.IO) { change() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.toUiErrorMessage()
                try {
                    snapshot = withContext(Dispatchers.IO) { port.snapshot() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    snapshot = null
                }
            } finally {
                saving = false
            }
        }
    }

    TerminalConsentControl(
        targetLabel = targetLabel,
        current = current,
        saving = saving,
        error = error,
        modalRequester = modalRequester,
        onChange = { mode ->
            save {
                when (mode) {
                    "Unrestricted" -> port.setUnrestricted()
                    "Sandboxed" -> port.setEnabled(true)
                    else -> port.setEnabled(false)
                }
            }
        },
    )
}

/** Presents terminal access consistently in Settings and onboarding. */
@Composable
internal fun TerminalAccessPage(
    port: TerminalConsentPort?,
    modalRequester: ComposeModalRequester,
) {
    Column {
        Text("Terminal Access", style = MaterialTheme.typography.headlineSmall)
        Text("Terminal access is optional. You can manage it later in Settings → Terminal Access.")
        if (port == null) {
            Text("Terminal access settings are unavailable for this connection.")
        } else {
            TerminalConsentSettings("Application server", port, modalRequester)
        }
    }
}
