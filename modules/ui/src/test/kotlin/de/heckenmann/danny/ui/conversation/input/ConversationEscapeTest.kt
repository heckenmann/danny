/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.conversation.input
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.CancellationToken
import de.heckenmann.danny.protocol.ConversationHistoryPage
import de.heckenmann.danny.protocol.ConversationImageResolution
import de.heckenmann.danny.protocol.ConversationInputPlacement
import de.heckenmann.danny.protocol.ConversationMessage
import de.heckenmann.danny.protocol.ConversationPort
import de.heckenmann.danny.protocol.ConversationPreferences
import de.heckenmann.danny.protocol.ConversationStreamRequest
import de.heckenmann.danny.protocol.ConversationStreamResult
import de.heckenmann.danny.protocol.ConversationStreamUpdate
import de.heckenmann.danny.protocol.ConversationSuggestionPort
import de.heckenmann.danny.protocol.SettingsPort
import de.heckenmann.danny.protocol.SettingsSnapshot
import de.heckenmann.danny.protocol.TodoPort
import de.heckenmann.danny.ui.conversation.*
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import de.heckenmann.danny.ui.status.InFlightStateHolder
import de.heckenmann.danny.ui.workspace.interaction.ComposerEscapeTracking
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Covers focus-scoped foreground cancellation at the composer and conversation transport boundaries. */
class ConversationEscapeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `inline composer cancels only the active stream and preserves the draft and partial result`() {
        exerciseForeground(ConversationInputPlacement.CONVERSATION_MESSAGE, streaming = true)
    }

    @Test
    fun `pinned composer cancels a foreground model or tool wait before the first chunk`() {
        exerciseForeground(ConversationInputPlacement.FIXED, streaming = false)
    }

    @Test
    fun `a held Escape does not cancel the next request and active IME composition takes priority`() {
        val key = ComposerEscapeKey()
        var calls = 0
        val cancel = {
            calls++
            true
        }

        key.observePress()
        assertFalse(key.dispatchPress(reserved = true, onEscape = cancel))
        key.observePress()
        assertFalse(key.dispatchPress(reserved = false, onEscape = cancel))
        key.observeRelease()
        assertEquals(0, calls)

        // A different control consumes the initial press; changing focus does not make its repeat fresh.
        key.observePress()
        key.observePress()
        assertFalse(key.dispatchPress(reserved = false, onEscape = cancel))
        key.observeRelease()
        assertEquals(0, calls)

        key.observePress()
        assertTrue(key.dispatchPress(reserved = false, onEscape = cancel))
        key.observePress()
        assertTrue(key.dispatchPress(reserved = false, onEscape = cancel))
        key.observeRelease()
        assertEquals(1, calls)
    }

    private fun exerciseForeground(
        placement: ConversationInputPlacement,
        streaming: Boolean,
    ) {
        val activeToken = AtomicReference<CancellationToken>()
        val history = AtomicReference<List<ConversationMessage>>(emptyList())
        val cancelled = CompletableDeferred<Unit>()
        val historyReloadStarted = CompletableDeferred<Unit>()
        val allowHistoryReload = CompletableDeferred<Unit>()
        val cancellations = AtomicInteger()
        val streams = AtomicInteger()
        val backgroundCancellations = AtomicInteger()
        val foreground =
            object : ConversationPort {
                override fun preferences() = ConversationPreferences(inputPlacement = placement)

                override suspend fun currentHistory(): List<ConversationMessage> {
                    val snapshot = history.get()
                    if (snapshot.isNotEmpty()) {
                        historyReloadStarted.complete(Unit)
                        allowHistoryReload.await()
                    }
                    return snapshot
                }

                override suspend fun latest() = ConversationHistoryPage(history.get(), 0, false)

                override suspend fun older(offset: Int) = ConversationHistoryPage(emptyList(), offset, false)

                override suspend fun stream(
                    request: ConversationStreamRequest,
                    token: CancellationToken,
                    onChunk: (ConversationStreamUpdate) -> Unit,
                ): ConversationStreamResult {
                    streams.incrementAndGet()
                    token.onCancelled {
                        cancellations.incrementAndGet()
                        cancelled.complete(Unit)
                    }
                    if (streaming) {
                        onChunk(ConversationStreamUpdate(request.assistantEntryId, "Partial"))
                    }
                    activeToken.set(token)
                    cancelled.await()
                    val partial =
                        ConversationMessage(
                            "assistant",
                            if (streaming) "Partial (cancelled)" else "(cancelled)",
                            id = request.assistantEntryId,
                        )
                    history.set(listOf(ConversationMessage("user", request.content, id = request.userEntryId), partial))
                    return ConversationStreamResult(partial)
                }

                override fun cancelActiveWork() {
                    backgroundCancellations.incrementAndGet()
                }

                override suspend fun interpolate(
                    draft: String,
                    token: CancellationToken,
                ): String = error("Unexpected interpolation")

                override suspend fun resolveImage(source: String): ConversationImageResolution = error("Unexpected image")

                override fun deleteMessage(id: String): Boolean = error("Unexpected deletion")

                override fun updateMessage(
                    id: String,
                    content: String,
                ): Boolean = error("Unexpected update")

                override suspend fun clearAndCreateWelcome(onCleared: suspend () -> Unit): Nothing = error("Unexpected clear")

                override fun updatePreferences(preferences: ConversationPreferences): Unit = error("Unexpected preferences update")
            }
        val activity = InFlightStateHolder()
        val otherFocus = FocusRequester()
        val settings =
            mockk<SettingsPort>(relaxed = true) {
                coEvery { snapshotAsync() } returns SettingsSnapshot(followUpSuggestionsEnabled = false)
            }
        // Keep the mocks stable across recompositions; creating them in setContent multiplies MockK work.
        val activityPort = mockk<ActivityPort>(relaxed = true)
        val todoPort = mockk<TodoPort>(relaxed = true)
        val suggestionPort = mockk<ConversationSuggestionPort>(relaxed = true)
        compose.setContent {
            MaterialTheme {
                ComposerEscapeTracking {
                    Column {
                        Box(
                            Modifier
                                .size(20.dp)
                                .focusRequester(otherFocus)
                                .onPreviewKeyEvent { true }
                                .focusable(),
                        )
                        Box(Modifier.size(600.dp, 460.dp)) {
                            ConversationPanel(
                                modalRequester = ComposeModalRequester { },
                                inFlight = activity,
                                activityPort = activityPort,
                                todoPort = todoPort,
                                conversationPort = foreground,
                                suggestionPort = suggestionPort,
                                settingsPort = settings,
                            )
                        }
                    }
                }
            }
        }
        compose.runOnIdle { activity.markAgentStart("independent-background-agent") }
        compose.onNodeWithContentDescription("Send message").assertExists()
        compose.onNodeWithContentDescription("Cancel response").assertDoesNotExist()
        val field = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.InsertTextAtCursor))
        field.performTextInput("Send this")
        compose.onNodeWithContentDescription("Send message").performClick()
        compose.waitUntil(10_000) { activeToken.get() != null }
        compose.runOnIdle { otherFocus.requestFocus() }
        field.performKeyInput { keyDown(Key.Escape) }
        assertFalse(activeToken.get().isCancelled)
        field.performClick().assertIsFocused().performKeyInput {
            advanceEventTime(750)
            keyUp(Key.Escape)
        }
        assertFalse(activeToken.get().isCancelled)

        // The trailing stop button is inside the field decorator but does not own the shortcut.
        val stop = compose.onNodeWithContentDescription("Cancel response")
        stop.performSemanticsAction(SemanticsActions.RequestFocus) { it().let {} }
        stop.assertIsFocused().performKeyInput { pressKey(Key.Escape) }
        assertFalse(activeToken.get().isCancelled)

        field.performClick().assertIsFocused().performTextInput("Queued follow-up")
        field.performKeyInput { pressKey(Key.Enter) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Queued (1)").fetchSemanticsNodes().size == 1 }
        field.performTextInput("Keep this draft")
        field.performKeyInput { pressKey(Key.Escape) }
        try {
            compose.waitUntil(10_000) { historyReloadStarted.isCompleted }
            compose.onNodeWithContentDescription("Send message").assertExists()
            compose.onNodeWithContentDescription("Cancel response").assertDoesNotExist()
            assertEquals(setOf("independent-background-agent"), activity.state.value.runningAgentIds)
        } finally {
            allowHistoryReload.complete(Unit)
        }
        compose.waitForIdle()
        field.performKeyInput { pressKey(Key.Escape) }
        assertEquals("Keep this draft", field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        compose.onNodeWithText("Queued follow-up").assertExists()
        assertEquals(1, cancellations.get())
        assertEquals(setOf("independent-background-agent"), activity.state.value.runningAgentIds)
        assertTrue(
            activity.state.value.streamingRequestIds
                .isEmpty(),
        )
        assertEquals(if (streaming) "Partial (cancelled)" else "(cancelled)", history.get().last().content)
        assertEquals(1, streams.get())
        assertEquals(0, backgroundCancellations.get())
    }
}
