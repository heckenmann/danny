/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.settings.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.SettingsSection
import de.heckenmann.danny.ui.application.ComposePanelServices
import de.heckenmann.danny.ui.components.HorizontalScrollViewport
import de.heckenmann.danny.ui.components.NavigationTab
import de.heckenmann.danny.ui.components.ScrollableColumn
import de.heckenmann.danny.ui.settings.TaskModelSettingsPanel
import de.heckenmann.danny.ui.settings.TaskModelSettingsState
import de.heckenmann.danny.ui.settings.agent.AgentSettingsPage
import de.heckenmann.danny.ui.settings.agent.MainAgentMemoryDraft
import de.heckenmann.danny.ui.settings.agent.TerminalAccessPage
import de.heckenmann.danny.ui.settings.certificates.CertificatesPanel
import de.heckenmann.danny.ui.settings.providers.ProviderManagementPanel
import de.heckenmann.danny.ui.settings.providers.ProviderManagementState
import de.heckenmann.danny.ui.settings.settingsPanel
import de.heckenmann.danny.ui.workspace.panels.PANEL_CONTENT_HORIZONTAL_PADDING
import kotlin.math.roundToInt

/** Gives global configuration stable, discoverable destinations without another workspace panel. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsWorkspacePanel(
    services: ComposePanelServices,
    onInitialTabWidthMeasured: (Int) -> Unit = {},
) {
    val navigation = services.settingsNavigation
    val density = LocalDensity.current
    val pages = remember(services.settings) { SettingsDestination.entries.associateWith { SettingsPageDraft() } }
    val providers = remember(services.providers) { ProviderManagementState() }
    val taskModels = remember(services.providers) { TaskModelSettingsState() }
    val memory = remember(services.mainAgentMemory) { MainAgentMemoryDraft() }
    val tabScrollState = rememberScrollState()
    var tabViewportWidth by remember { mutableStateOf(0) }
    var initialTabWidthReported by remember { mutableStateOf(false) }
    LaunchedEffect(tabViewportWidth, tabScrollState.maxValue) {
        val contentWidth = tabViewportWidth + tabScrollState.maxValue
        if (!initialTabWidthReported && contentWidth > 0) {
            initialTabWidthReported = true
            onInitialTabWidthMeasured(
                with(density) {
                    (contentWidth.toDp() + PANEL_CONTENT_HORIZONTAL_PADDING * 2).value.roundToInt()
                },
            )
        }
    }
    Column(Modifier.fillMaxSize()) {
        HorizontalScrollViewport(tabScrollState, "Settings tabs scrollbar") {
            PrimaryScrollableTabRow(
                scrollState = tabScrollState,
                selectedTabIndex = navigation.destination.ordinal,
                modifier = Modifier.onSizeChanged { tabViewportWidth = it.width }.testTag("settings-tab-row"),
                edgePadding = 0.dp,
            ) {
                SettingsDestination.entries.forEach { destination ->
                    NavigationTab(
                        selected = destination == navigation.destination,
                        onClick = { navigation.destination = destination },
                        label = destination.label,
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (navigation.destination) {
                SettingsDestination.TASK_MODELS -> TaskModelSettingsPanel(services.providers, taskModels)
                SettingsDestination.PROVIDERS ->
                    ProviderManagementPanel(
                        services.settings,
                        services.providers,
                        providers,
                        onSaved = services.onSettingsChanged,
                        onRunOnboarding = services.onRunOnboarding,
                    )
                SettingsDestination.AGENT ->
                    AgentSettingsPage(
                        services.settings,
                        services.mainAgentMemory,
                        pages.getValue(SettingsDestination.AGENT),
                        memoryDraft = memory,
                        agents = services.agents,
                        onSaved = services.onSettingsChanged,
                    )
                SettingsDestination.TERMINAL_ACCESS ->
                    ScrollableColumn("Terminal access scrollbar") {
                        TerminalAccessPage(services.serverTerminalConsent, services.modalRequester)
                    }
                SettingsDestination.CERTIFICATES -> CertificatesPanel(services.certificates, services.modalRequester)
                else ->
                    settingsPanel(
                        settingsPort = services.settings,
                        onSettingsChanged = services.onSettingsChanged,
                        updatePort = services.updates,
                        updateState = services.updateState.value,
                        onUpdateStateChanged = services.onUpdateStateChanged,
                        section =
                            if (navigation.destination ==
                                SettingsDestination.UPDATES
                            ) {
                                SettingsSection.UPDATES
                            } else {
                                SettingsSection.APPEARANCE
                            },
                        state = pages.getValue(navigation.destination),
                    )
            }
        }
    }
}
