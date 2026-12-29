/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.workspace

import androidx.compose.runtime.Composable
import de.heckenmann.danny.ui.agents.*
import de.heckenmann.danny.ui.application.*
import de.heckenmann.danny.ui.canvas.*
import de.heckenmann.danny.ui.components.*
import de.heckenmann.danny.ui.conversation.*
import de.heckenmann.danny.ui.conversation.models.ConversationWorkspacePanel
import de.heckenmann.danny.ui.directories.DirectoryAccessPanel
import de.heckenmann.danny.ui.files.*
import de.heckenmann.danny.ui.info.AboutPanel
import de.heckenmann.danny.ui.modal.*
import de.heckenmann.danny.ui.settings.*
import de.heckenmann.danny.ui.settings.navigation.SettingsWorkspacePanel
import de.heckenmann.danny.ui.skills.SkillsPanel
import de.heckenmann.danny.ui.status.*
import de.heckenmann.danny.ui.tables.TableGrantedSources
import de.heckenmann.danny.ui.tables.TablePanel
import de.heckenmann.danny.ui.todo.*
import de.heckenmann.danny.ui.workspace.*

/**
 * Selects and renders the body for a workspace panel.
 *
 * @param window Panel descriptor
 * @param panelServices Services required by the panel body
 */
@Composable
internal fun WindowBody(
    window: ComposeWorkspaceWindow,
    panelServices: ComposePanelServices,
    canvasWorkspace: CanvasWorkspace,
    onInitialTabWidthMeasured: (Int) -> Unit,
) {
    when (window.id) {
        "chat" ->
            ConversationWorkspacePanel(panelServices)
        "todos" ->
            TodoPanel(
                todoPort = panelServices.todos,
                modalRequester = panelServices.modalRequester,
                lifecycle = panelServices.lifecycle,
            )
        "files" ->
            FilesPanel(
                workspaceFileService = panelServices.workspaceFiles,
                canvasOperations = panelServices.canvas,
                modalRequester = panelServices.modalRequester,
                activityPort = panelServices.activity,
                canvasWorkspace = canvasWorkspace,
                pdfViewer = panelServices.pdfViewer,
            )
        "agents" ->
            SubAgentsPanel(
                agentPort = panelServices.agents,
                providerPort = panelServices.providers,
                modalRequester = panelServices.modalRequester,
                activityPort = panelServices.activity,
                todoPort = panelServices.todos,
            )
        "settings" ->
            SettingsWorkspacePanel(panelServices, onInitialTabWidthMeasured)
        "skills" ->
            SkillsPanel(
                skillPort = panelServices.skills,
                localSkillImport = panelServices.localSkillImport,
                activityPort = panelServices.activity,
                modalRequester = panelServices.modalRequester,
            )
        "canvas" ->
            CanvasPanel(
                canvasOperations = panelServices.canvas,
                workspaceFileService = panelServices.workspaceFiles,
                settingsPort = panelServices.settings,
                modalRequester = panelServices.modalRequester,
                activityPort = panelServices.activity,
                session = canvasWorkspace.session,
                openFiles = canvasWorkspace.openFiles,
            )
        "tables" -> WorkspaceTablesPanel(panelServices)
        "directories" ->
            DirectoryAccessPanel(
                directoryAccess = panelServices.directoryAccess,
                directoryChanges = panelServices.directoryChanges,
                grantedDirectoryBrowser = panelServices.grantedDirectoryBrowser,
                clientDirectoryAccess = panelServices.clientDirectoryAccess,
                modalRequester = panelServices.modalRequester,
            )
        "about" -> AboutPanel(panelServices.applicationInformation, panelServices.openSourceLicenses, onInitialTabWidthMeasured)
    }
}

@Composable
private fun WorkspaceTablesPanel(services: ComposePanelServices) {
    TablePanel(
        services.workspaceTables,
        services.workspaceFiles,
        services.modalRequester,
        services.tableState,
        services.workspaceTableImport,
        services.grantedDirectoryBrowser?.let { TableGrantedSources(services.directoryAccess, it) },
    )
}
