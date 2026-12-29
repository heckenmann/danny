/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import de.heckenmann.danny.protocol.ApplicationPort
import io.grpc.Channel

/** The only presentation port bundle: every server-owned operation uses this channel. */
internal class GrpcDesktopApplicationPort(
    channel: Channel,
    directory: GrpcDesktopDirectoryGrantAdministrationClient,
) : ApplicationPort {
    private val runtime = GrpcDesktopRuntimeClient(channel)
    private val reference = GrpcDesktopReferenceClient(channel)
    private val chat = GrpcDesktopConversationClient(channel)
    private val admin = GrpcDesktopAdministrationClient(channel)

    override val layout = GrpcWorkspaceLayoutPort(channel)
    override val lifecycle = runtime
    override val applicationInformation = runtime
    override val mainAgentMemory = reference
    override val skills = reference
    override val localSkillImport = GrpcDesktopSkillImportClient(channel)
    override val openSourceLicenses = reference
    override val activity = GrpcDesktopActivityClient(channel)
    override val settings = GrpcDesktopSettingsClient(channel)
    override val updates = GrpcDesktopUpdateClient(channel)
    override val conversation = chat
    override val conversationSuggestions = chat
    override val providers = GrpcDesktopProviderClient(channel)
    override val onboarding = GrpcDesktopOnboardingClient(channel)
    override val canvas = GrpcDesktopCanvasClient(channel)
    override val agents = GrpcDesktopAgentClient(channel)
    override val todos = GrpcDesktopTodoClient(channel)
    override val workspaceFiles = GrpcDesktopWorkspaceFileClient(channel)
    override val workspaceTables = GrpcDesktopTableClient(channel)
    override val workspaceTableImport get() = workspaceTables
    override val serverTerminalConsent get() = admin.terminalOrNull
    override val certificates get() = admin.certificatesOrNull
    override val directoryAccess = directory
    private val directoryWatch = GrpcDesktopDirectoryChangeClient(channel)
    override val directoryChanges get() = directoryWatch
    override val grantedDirectoryBrowser get() = directoryWatch

    override fun cancelActiveWork() = runtime.cancelActiveWork()
}
