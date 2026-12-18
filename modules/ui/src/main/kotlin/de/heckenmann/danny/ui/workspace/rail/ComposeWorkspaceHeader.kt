/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.workspace.rail
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.ProjectMetadata
import de.heckenmann.danny.ui.agents.*
import de.heckenmann.danny.ui.application.*
import de.heckenmann.danny.ui.canvas.*
import de.heckenmann.danny.ui.components.*
import de.heckenmann.danny.ui.conversation.*
import de.heckenmann.danny.ui.files.*
import de.heckenmann.danny.ui.modal.*
import de.heckenmann.danny.ui.settings.*
import de.heckenmann.danny.ui.status.*
import de.heckenmann.danny.ui.status.ModelCapabilityWarningBadges
import de.heckenmann.danny.ui.status.ModelCapabilityWarnings
import de.heckenmann.danny.ui.todo.*
import de.heckenmann.danny.ui.workspace.*
import de.heckenmann.danny.ui.workspace.interaction.*
import de.heckenmann.danny.ui.workspace.panels.*
import de.heckenmann.danny.ui.workspace.rail.*

@Composable
internal fun ComposeWorkspaceHeader(
    inFlight: InFlightState,
    capabilityWarnings: ModelCapabilityWarnings = ModelCapabilityWarnings(),
    onStopAll: () -> Unit = {},
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ComposeWorkspaceBrand()
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = ProjectMetadata.DISPLAY_NAME,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = inFlight.lastAgentChange?.let { "Last agent update · $it" } ?: "Compose Multiplatform workspace",
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        ModelCapabilityWarningBadges(warnings = capabilityWarnings)
        InFlightIndicator(state = inFlight, onStopAll = onStopAll)
    }
}

@Composable
internal fun PanelWidthSlider(
    current: Int,
    onWidthChange: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val sliderState =
        remember(current) {
            SliderState(
                value = current.toFloat(),
                trackRange = MIN_PANEL_WIDTH.toFloat()..MAX_PANEL_WIDTH.toFloat(),
            )
        }
    ModalDialogLayout(
        body = {
            Text(
                text = "${sliderState.value.toInt()} px",
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyLarge,
            )
            Slider(
                state = sliderState,
                onValueChange = { sliderState.value = it },
                onValueChangeFinished = { onWidthChange(sliderState.value.toInt().coerceIn(MIN_PANEL_WIDTH, MAX_PANEL_WIDTH)) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        footer = {
            modalSecondaryButton(label = "Cancel", onClick = onDismiss)
            modalPrimaryButton(
                label = "Apply width",
                onClick = {
                    onWidthChange(sliderState.value.toInt().coerceIn(MIN_PANEL_WIDTH, MAX_PANEL_WIDTH))
                    onDismiss()
                },
            )
        },
    )
}
