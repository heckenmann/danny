/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.conversation.input

import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.AgentActivity
import de.heckenmann.danny.protocol.AgentSummary
import de.heckenmann.danny.protocol.CancellationToken
import de.heckenmann.danny.protocol.ConversationClearResult
import de.heckenmann.danny.protocol.ConversationCompletionEvent
import de.heckenmann.danny.protocol.ConversationHistoryPage
import de.heckenmann.danny.protocol.ConversationImageResolution
import de.heckenmann.danny.protocol.ConversationMessage
import de.heckenmann.danny.protocol.ConversationPort
import de.heckenmann.danny.protocol.ConversationPreferences
import de.heckenmann.danny.protocol.ConversationStreamRequest
import de.heckenmann.danny.protocol.ConversationStreamResult
import de.heckenmann.danny.protocol.ConversationStreamUpdate
import de.heckenmann.danny.protocol.ConversationSuggestionPort
import de.heckenmann.danny.protocol.ConversationSuggestionRequest
import de.heckenmann.danny.protocol.ConversationSuggestionResult
import de.heckenmann.danny.protocol.ProviderConfiguration
import de.heckenmann.danny.protocol.SettingsPort
import de.heckenmann.danny.protocol.SettingsSnapshot
import de.heckenmann.danny.protocol.TodoChange
import de.heckenmann.danny.protocol.TodoItem
import de.heckenmann.danny.protocol.TodoPort
import de.heckenmann.danny.protocol.TodoProgress
import de.heckenmann.danny.protocol.TodoState
import de.heckenmann.danny.protocol.TodoUpdate
import de.heckenmann.danny.protocol.ToolActivity

/** Deterministic test ports for composer UI fixtures; no mocks, network, or agent startup. */
internal class ComposerPanelTestPorts(
    interpolationEnabled: Boolean = false,
) {
    val activity: ActivityPort =
        object : ActivityPort {
            override fun addToolListener(listener: (ToolActivity) -> Unit): AutoCloseable = AutoCloseable {}

            override fun addAgentListener(listener: (AgentActivity) -> Unit): AutoCloseable = AutoCloseable {}
        }

    val suggestions: ConversationSuggestionPort =
        object : ConversationSuggestionPort {
            override suspend fun generate(
                request: ConversationSuggestionRequest,
                token: CancellationToken,
            ): ConversationSuggestionResult = error("Unexpected follow-up suggestion request")

            override fun addCompletionListener(listener: (ConversationCompletionEvent) -> Unit): AutoCloseable = AutoCloseable {}
        }

    val settings: SettingsPort =
        object : SettingsPort {
            private val fixtureSettings =
                SettingsSnapshot(
                    automaticPromptInterpolation = interpolationEnabled,
                    followUpSuggestionsEnabled = false,
                )

            override fun snapshot(): SettingsSnapshot = fixtureSettings

            override suspend fun snapshotAsync(): SettingsSnapshot = snapshot()

            override fun save(
                settings: SettingsSnapshot,
                providerConfiguration: ProviderConfiguration?,
            ): Unit = error("Unexpected settings save")

            override fun addChangeListener(listener: (SettingsSnapshot) -> Unit): AutoCloseable = AutoCloseable {}
        }

    val todos: TodoPort =
        object : TodoPort {
            override fun list(): List<TodoItem> = emptyList()

            override fun agents(): List<AgentSummary> = emptyList()

            override fun add(description: String): TodoItem = error("Unexpected to-do creation")

            override fun updateDescription(
                todoId: String,
                description: String,
            ): Boolean = error("Unexpected to-do description update")

            override fun update(update: TodoUpdate): Boolean = error("Unexpected to-do update")

            override fun updateStatus(
                todoId: String,
                status: TodoState,
            ): Boolean = error("Unexpected to-do status update")

            override fun updateAssignedAgent(
                todoId: String,
                agentId: String?,
            ): Boolean = error("Unexpected to-do assignment")

            override fun start(todoId: String): Boolean = error("Unexpected to-do start")

            override fun stop(todoId: String): Boolean = error("Unexpected to-do stop")

            override fun startAll(): Unit = error("Unexpected to-do batch start")

            override fun stopAll(): Unit = error("Unexpected to-do batch stop")

            override fun reorder(orderedIds: List<String>): Boolean = error("Unexpected to-do reorder")

            override fun remove(todoId: String): Boolean = error("Unexpected to-do removal")

            override fun addListener(listener: (TodoChange) -> Unit): AutoCloseable = AutoCloseable {}

            override fun addProgressListener(listener: (TodoProgress) -> Unit): AutoCloseable = AutoCloseable {}
        }
}

/** Empty history by default; each interaction test overrides only its scenario-specific operations. */
internal abstract class ComposerConversationTestPort(
    private val history: List<ConversationMessage> = emptyList(),
) : ConversationPort {
    override fun preferences(): ConversationPreferences = ConversationPreferences()

    override suspend fun currentHistory(): List<ConversationMessage> = history

    override suspend fun latest(): ConversationHistoryPage = ConversationHistoryPage(history, 0, false)

    override suspend fun older(offset: Int): ConversationHistoryPage = ConversationHistoryPage(emptyList(), offset, false)

    override suspend fun interpolate(
        draft: String,
        token: CancellationToken,
    ): String = error("Unexpected interpolation")

    override suspend fun stream(
        request: ConversationStreamRequest,
        token: CancellationToken,
        onChunk: (ConversationStreamUpdate) -> Unit,
    ): ConversationStreamResult = error("Unexpected stream")

    override suspend fun resolveImage(source: String): ConversationImageResolution = error("Unexpected image")

    override fun deleteMessage(id: String): Boolean = error("Unexpected deletion")

    override fun updateMessage(
        id: String,
        content: String,
    ): Boolean = error("Unexpected update")

    override fun cancelActiveWork(): Unit = error("Unexpected cancellation")

    override suspend fun clearAndCreateWelcome(onCleared: suspend () -> Unit): ConversationClearResult = error("Unexpected clear")

    override fun updatePreferences(preferences: ConversationPreferences): Unit = error("Unexpected preference update")
}
