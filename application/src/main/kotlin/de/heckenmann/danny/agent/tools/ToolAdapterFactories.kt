/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.AgentManager
import de.heckenmann.danny.agent.LLMProvider
import de.heckenmann.danny.agent.config.AgentToolConfigService
import de.heckenmann.danny.agent.provider.ProviderCatalogService
import de.heckenmann.danny.agent.tools.api.ToolSettings
import de.heckenmann.danny.agent.tools.api.ToolSettingsPort
import de.heckenmann.danny.agent.tools.api.ToolSettingsUpdate
import de.heckenmann.danny.canvas.CanvasChangeActorContext
import de.heckenmann.danny.canvas.CanvasOperations
import de.heckenmann.danny.config.AppConfigBean
import de.heckenmann.danny.knowledge.ConversationStore
import de.heckenmann.danny.knowledge.MemoryStore
import de.heckenmann.danny.knowledge.TodoStore
import de.heckenmann.danny.workspace.WorkspaceDownloadService
import de.heckenmann.danny.workspace.WorkspaceFileService
import de.heckenmann.danny.workspace.layout.WorkspaceLayoutService
import org.springframework.beans.factory.ObjectProvider

/** Compatibility factory routing application canvas collaborators through the tool-owned port. */
fun canvasTool(
    canvas: CanvasOperations,
    conversations: ConversationStore,
    workspaceFiles: WorkspaceFileService,
    changeActorContext: CanvasChangeActorContext = CanvasChangeActorContext(),
) = de.heckenmann.danny.agent.tools.canvas
    .CanvasTool(CanvasToolPortAdapter(canvas, conversations, workspaceFiles, changeActorContext))

/** Compatibility factory routing application workspace collaborators through the tool-owned port. */
fun workspaceFileTool(
    files: WorkspaceFileService,
    provider: ObjectProvider<LLMProvider>,
    downloads: WorkspaceDownloadService? = null,
) = de.heckenmann.danny.agent.tools
    .WorkspaceFileTool(WorkspaceFileToolPortAdapter(files, provider, downloads))

/** Compatibility factory routing application layout collaborators through the tool-owned port. */
fun workspaceLayoutTool(layout: WorkspaceLayoutService) =
    de.heckenmann.danny.agent.tools
        .WorkspaceLayoutTool(WorkspaceLayoutToolPortAdapter(layout))

/** Compatibility factory routing application todo collaborators through the tool-owned port. */
fun todosTool(
    todoStore: TodoStore,
    memoryStore: MemoryStore,
    manager: AgentManager,
) = de.heckenmann.danny.agent.tools
    .TodosTool(TodoToolPortAdapter(todoStore, memoryStore, { manager.todoManager }, { manager }))

/** Compatibility factory routing application agent collaborators through the tool-owned port. */
fun agentListTool(
    manager: AgentManager,
    config: AgentToolConfigService,
) = AgentListTool(AgentToolPortAdapter(manager, config, manager.memoryStore))

/** Compatibility factory routing application agent collaborators through the tool-owned port. */
fun agentCreateTool(manager: AgentManager) =
    AgentCreateTool(AgentToolPortAdapter(manager, manager.agentToolConfigService, manager.memoryStore))

/** Compatibility factory routing application agent collaborators through the tool-owned port. */
fun agentDeleteTool(manager: AgentManager) =
    AgentDeleteTool(AgentToolPortAdapter(manager, manager.agentToolConfigService, manager.memoryStore))

/** Compatibility factory routing application agent collaborators through the tool-owned port. */
fun agentLogTool(manager: AgentManager) = AgentLogTool(AgentToolPortAdapter(manager, manager.agentToolConfigService, manager.memoryStore))

/** Compatibility factory routing application agent collaborators through the tool-owned port. */
fun agentShowTool(
    manager: AgentManager,
    config: AgentToolConfigService,
) = AgentShowTool(AgentToolPortAdapter(manager, config, manager.memoryStore))

/** Factory for isolated context-tool tests with the persisted provider catalog. */
fun contextTool(
    appConfig: AppConfigBean,
    providerCatalog: ProviderCatalogService,
    runtimeDiagnostics: RuntimeDiagnosticsProvider,
) = ContextTool(LegacySettingsPort(appConfig, providerCatalog), runtimeDiagnostics)

/** Compatibility factory supplying the mutable application timeout to the provider-neutral registry. */
fun toolRegistry(
    tools: List<DannyTool>,
    eventBus: ToolEventBus,
    appConfig: AppConfigBean,
) = de.heckenmann.danny.agent.tools
    .ToolRegistry(tools, eventBus) { appConfig.timeoutSeconds }

private class LegacySettingsPort(
    private val config: AppConfigBean,
    private val providerCatalog: ProviderCatalogService,
) : ToolSettingsPort {
    override fun read() =
        ToolSettings(
            config.fontSize,
            config.llmProvider,
            providerCatalog.activeModelId(),
            config.openAiBaseUrl,
            config.openAiApiKey.isNotBlank(),
            config.timeoutSeconds,
            config.uiScalePercent,
        )

    override fun update(update: ToolSettingsUpdate): ToolSettings = read()
}
