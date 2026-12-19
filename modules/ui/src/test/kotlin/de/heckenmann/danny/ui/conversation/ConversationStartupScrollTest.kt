/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

@file:Suppress("ktlint:standard:no-wildcard-imports")

package de.heckenmann.danny.ui.conversation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import de.heckenmann.danny.ui.agents.*
import de.heckenmann.danny.ui.application.*
import de.heckenmann.danny.ui.canvas.*
import de.heckenmann.danny.ui.components.*
import de.heckenmann.danny.ui.conversation.*
import de.heckenmann.danny.ui.files.*
import de.heckenmann.danny.ui.modal.*
import de.heckenmann.danny.ui.settings.*
import de.heckenmann.danny.ui.status.*
import de.heckenmann.danny.ui.todo.*
import de.heckenmann.danny.ui.workspace.*
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertTrue
import de.heckenmann.danny.protocol.ConversationMessage as Message

class ConversationStartupScrollTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `scrolls to bottom on startup when conversation history is not empty`() {
        val messages = (1..20).map { Message("user", "message $it") }
        val listState = mutableListOf<androidx.compose.foundation.lazy.LazyListState>()
        composeTestRule.setContent {
            val state = rememberLazyListState()
            listState.add(state)
            LazyColumn(state = state, modifier = Modifier.fillMaxSize(), reverseLayout = true) {
                items(messages) { message ->
                    Text(message.content)
                }
            }
            ConversationStartupScrollEffect(messages, state)
        }
        composeTestRule.waitForIdle()
        // With reverseLayout, newest items are at index 0.
        assertTrue(
            !listState.single().canScrollBackward,
            "expected canScrollBackward=false after startup scroll",
        )
    }
}
