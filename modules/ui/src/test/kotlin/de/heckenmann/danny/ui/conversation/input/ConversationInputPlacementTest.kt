/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.conversation.input
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.CancellationToken
import de.heckenmann.danny.protocol.ConversationInputPlacement
import de.heckenmann.danny.protocol.ConversationPreferences
import de.heckenmann.danny.protocol.ConversationStreamRequest
import de.heckenmann.danny.protocol.ConversationStreamResult
import de.heckenmann.danny.protocol.ConversationStreamUpdate
import de.heckenmann.danny.ui.conversation.*
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import de.heckenmann.danny.ui.status.InFlightStateHolder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import de.heckenmann.danny.protocol.ConversationMessage as Message

/** Verifies both composer placements in the complete conversation panel. */
class ConversationInputPlacementTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `submitting in the same UI turn as an edit sends the refined draft`() {
        val interpolatedDraft = CompletableDeferred<String>()
        val releaseInterpolation = CompletableDeferred<String>()
        val sent = CompletableDeferred<String>()
        val conversation =
            object : ComposerConversationTestPort() {
                override suspend fun interpolate(
                    draft: String,
                    token: CancellationToken,
                ): String {
                    interpolatedDraft.complete(draft)
                    return releaseInterpolation.await()
                }

                override suspend fun stream(
                    request: ConversationStreamRequest,
                    token: CancellationToken,
                    onChunk: (ConversationStreamUpdate) -> Unit,
                ): ConversationStreamResult {
                    sent.complete(request.content)
                    return ConversationStreamResult(
                        Message(role = "assistant", content = "Response", id = request.assistantEntryId),
                    )
                }
            }
        val fixture = ComposerPanelTestPorts(interpolationEnabled = true)
        val inFlight = InFlightStateHolder()
        composeTestRule.setContent {
            MaterialTheme {
                ConversationPanel(
                    modalRequester = ComposeModalRequester { },
                    inFlight = inFlight,
                    activityPort = fixture.activity,
                    todoPort = fixture.todos,
                    conversationPort = conversation,
                    suggestionPort = fixture.suggestions,
                    settingsPort = fixture.settings,
                )
            }
        }

        val field = composeTestRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.InsertTextAtCursor))
        field.performTextInput("Draft")
        val insertText = checkNotNull(field.fetchSemanticsNode().config[SemanticsActions.InsertTextAtCursor].action)
        val send = composeTestRule.onNodeWithContentDescription("Send message")
        val submit = checkNotNull(send.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        composeTestRule.runOnIdle {
            assertTrue(insertText(AnnotatedString(" with its last edit")))
            assertTrue(submit())
        }
        composeTestRule.waitUntil { interpolatedDraft.isCompleted }
        assertEquals("Draft with its last edit", runBlocking { interpolatedDraft.await() })
        releaseInterpolation.complete("Refined draft")
        composeTestRule.waitUntil { sent.isCompleted }
        assertEquals("Refined draft", runBlocking { sent.await() })
    }

    @Test
    fun `empty prompt appears above the composer after retrying startup history`() {
        val failHistoryLoad = CompletableDeferred<Unit>()
        val firstLoad = AtomicBoolean(true)
        val conversationPort =
            object : ComposerConversationTestPort() {
                override suspend fun currentHistory(): List<Message> {
                    if (firstLoad.getAndSet(false)) {
                        failHistoryLoad.await()
                        error("History temporarily unavailable")
                    }
                    return emptyList()
                }

                override fun updatePreferences(preferences: ConversationPreferences) {
                    assertEquals(ConversationInputPlacement.FIXED, preferences.inputPlacement)
                }
            }
        val fixture = ComposerPanelTestPorts()
        val inFlight = InFlightStateHolder()
        composeTestRule.setContent {
            MaterialTheme {
                Box(Modifier.size(360.dp, 260.dp)) {
                    ConversationPanel(
                        modalRequester = ComposeModalRequester { },
                        inFlight = inFlight,
                        activityPort = fixture.activity,
                        todoPort = fixture.todos,
                        conversationPort = conversationPort,
                        suggestionPort = fixture.suggestions,
                        settingsPort = fixture.settings,
                    )
                }
            }
        }

        fun assertPromptAbove(composerTop: androidx.compose.ui.unit.Dp) {
            val viewport = composeTestRule.onNodeWithContentDescription("Conversation history").getBoundsInRoot()
            val title = composeTestRule.onNodeWithText("No conversation yet").getBoundsInRoot()
            val body = composeTestRule.onNodeWithText("Write a message below to begin.").getBoundsInRoot()
            assertTrue(title.top >= viewport.top, "Empty prompt title is clipped above the conversation viewport")
            assertTrue(body.bottom <= composerTop, "Empty prompt is covered by the composer")
        }

        composeTestRule.onNodeWithText("No conversation yet").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Loading conversation history").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Conversation history scrollbar").assertDoesNotExist()
        failHistoryLoad.complete(Unit)
        composeTestRule.waitUntil {
            composeTestRule.onAllNodesWithText("Could not load conversation history.").fetchSemanticsNodes().size == 1
        }
        composeTestRule.onNodeWithContentDescription("Loading conversation history").assertDoesNotExist()
        composeTestRule.onNodeWithText("No conversation yet").assertDoesNotExist()
        composeTestRule.onNodeWithText("Retry").performClick()
        composeTestRule.waitUntil { composeTestRule.onAllNodesWithText("No conversation yet").fetchSemanticsNodes().size == 1 }
        composeTestRule.onNodeWithContentDescription("Loading conversation history").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Conversation history scrollbar").assertDoesNotExist()
        val pin = composeTestRule.onNodeWithContentDescription("Pin input field to panel")
        assertPromptAbove(pin.getBoundsInRoot().top)
        pin.performClick()
        composeTestRule.waitForIdle()
        assertPromptAbove(composeTestRule.onNodeWithTag("conversation-input-overlay").getBoundsInRoot().top)
        composeTestRule.onNodeWithContentDescription("Conversation history scrollbar").assertDoesNotExist()
    }

    @Test
    fun `inline input scrolls away while pinned input overlays scrolling messages`() {
        val history =
            (1..30).map { index ->
                Message(role = if (index % 2 == 0) "user" else "assistant", content = "message-$index", id = "id-$index")
            }
        val persistedPlacements = Channel<ConversationPreferences>(Channel.UNLIMITED)
        val finishHistoryLoad = CompletableDeferred<Unit>()
        val conversationPort =
            object : ComposerConversationTestPort(history) {
                override suspend fun currentHistory(): List<Message> {
                    finishHistoryLoad.await()
                    return history
                }

                override fun updatePreferences(preferences: ConversationPreferences) {
                    check(persistedPlacements.trySend(preferences).isSuccess)
                }
            }
        val fixture = ComposerPanelTestPorts()
        val inFlight = InFlightStateHolder()
        lateinit var listState: LazyListState

        composeTestRule.setContent {
            MaterialTheme {
                Box(Modifier.size(440.dp, 320.dp)) {
                    ConversationPanel(
                        modalRequester = ComposeModalRequester { },
                        inFlight = inFlight,
                        activityPort = fixture.activity,
                        todoPort = fixture.todos,
                        conversationPort = conversationPort,
                        suggestionPort = fixture.suggestions,
                        settingsPort = fixture.settings,
                        onScrollStateObserved = { _, observed -> listState = observed },
                        modelSelector = { androidx.compose.material3.Text("Composer model selector") },
                    )
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("Loading conversation history").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Pin input field to panel").assertIsDisplayed()
        finishHistoryLoad.complete(Unit)
        // Await the asynchronous load and lazy-row rendering before checking the layout.
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithContentDescription("Loading conversation history").fetchSemanticsNodes().isEmpty() &&
                composeTestRule.onAllNodesWithText("message-30").fetchSemanticsNodes().size == 1
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Loading conversation history").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Conversation history scrollbar").assertIsDisplayed()
        composeTestRule.onNodeWithText("message-30").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Pin input field to panel").assertIsDisplayed()
        composeTestRule.onNodeWithText("Composer model selector").assertIsDisplayed()

        runBlocking { listState.scrollToItem(15) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Pin input field to panel").assertDoesNotExist()
        composeTestRule.onNodeWithText("Composer model selector").assertDoesNotExist()
        runBlocking { listState.scrollToItem(0) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Pin input field to panel").performClick()
        composeTestRule.waitForIdle()
        assertEquals(ConversationInputPlacement.FIXED, runBlocking { persistedPlacements.receive() }.inputPlacement)
        composeTestRule.onNodeWithTag("conversation-input-overlay").assertIsDisplayed()
        composeTestRule.onNodeWithText("Composer model selector").assertIsDisplayed()

        runBlocking { listState.scrollToItem(15) }
        composeTestRule.waitForIdle()
        val overlay = composeTestRule.onNodeWithTag("conversation-input-overlay").getBoundsInRoot()
        val viewport = composeTestRule.onNodeWithContentDescription("Conversation history").getBoundsInRoot()
        val overlayTop = with(composeTestRule.density) { (overlay.top - viewport.top).roundToPx() }
        val overlayBottom = with(composeTestRule.density) { (overlay.bottom - viewport.top).roundToPx() }

        assertTrue(
            listState.layoutInfo.visibleItemsInfo.any { item ->
                item.offset < overlayBottom && item.offset + item.size > overlayTop
            },
            "Conversation messages must occupy the space behind the input overlay while scrolling",
        )
        composeTestRule.onNodeWithTag("conversation-input-overlay").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Use conversation message input").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Use conversation message input").performClick()
        composeTestRule.waitForIdle()
        assertEquals(ConversationInputPlacement.CONVERSATION_MESSAGE, runBlocking { persistedPlacements.receive() }.inputPlacement)
        composeTestRule.onNodeWithTag("conversation-input-overlay").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Pin input field to panel").assertIsDisplayed()
    }
}
