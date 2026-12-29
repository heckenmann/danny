/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

/** Complete bidirectional contract used by the desktop presentation. */
interface ApplicationPort {
    /** Conversation commands and streaming responses. */
    val conversation: ConversationPort

    /** Non-persistent follow-up question inspiration and response completion events. */
    val conversationSuggestions: ConversationSuggestionPort

    /** Todo commands and asynchronous updates. */
    val todos: TodoPort

    /** Sub-agent lifecycle and configuration commands. */
    val agents: AgentPort

    /** Provider catalog and model discovery commands. */
    val providers: ProviderPort

    /** Runtime and presentation settings. */
    val settings: SettingsPort

    /** Server terminal consent for an authorized administrative connection. */
    val serverTerminalConsent: TerminalConsentPort? get() = null

    /** Managed CA certificates for an authorized administrative connection. */
    val certificates: CertificateTrustPort? get() = null

    /** Recipient-facing open-source license documents bundled with this application build. */
    val openSourceLicenses: OpenSourceLicensePort

    /** Read-only local application and runtime metadata for the About panel. */
    val applicationInformation: ApplicationInformationPort

    /** Application update discovery, staging, and explicit installation commands. */
    val updates: UpdatePort

    /** First-run provider and model onboarding owned by the connected Danny server. */
    val onboarding: OnboardingPort

    /** Durable editable memory owned by the main agent. */
    val mainAgentMemory: MainAgentMemoryPort

    /** Searchable reusable Markdown skills. */
    val skills: SkillPort

    /** Desktop-only local bundle import, if supported by this application transport. */
    val localSkillImport: LocalSkillImportPort? get() = null

    /** Workspace file commands. */
    val workspaceFiles: WorkspaceFilePort

    /** Managed table operations exposed by the local desktop transport. */
    val workspaceTables: WorkspaceTablePort? get() = null

    /** Private table import previews available only through the supported desktop transport. */
    val workspaceTableImport: WorkspaceTableImportPort? get() = null

    /** Explicitly approved additional directory roots. */
    val directoryAccess: DirectoryGrantAdministrationPort

    /** Optional local desktop notifications for directory grants. */
    val directoryChanges: DirectoryChangePort? get() = null

    /** Optional local desktop listing for explicitly granted directories. */
    val grantedDirectoryBrowser: GrantedDirectoryBrowserPort? get() = null

    /** Structured canvas commands. */
    val canvas: CanvasPort

    /** Persisted workspace layout commands. */
    val layout: WorkspaceLayoutPort

    /** Asynchronous server-to-UI activity events. */
    val activity: ActivityPort

    /** Application lifecycle state. */
    val lifecycle: LifecyclePort

    /** Requests cancellation of all active work. */
    fun cancelActiveWork()
}
