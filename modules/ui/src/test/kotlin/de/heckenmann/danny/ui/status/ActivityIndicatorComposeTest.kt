/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

@file:Suppress("ktlint:standard:no-wildcard-imports", "FunctionName")

package de.heckenmann.danny.ui.status

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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

/**
 * Compose tests for the header in-flight activity indicator.
 */
class ActivityIndicatorComposeTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `indicator is hidden when no activity is in flight`() {
        composeTestRule.setContent {
            MaterialTheme {
                InFlightIndicator(state = InFlightState())
            }
        }
        composeTestRule.onNodeWithContentDescription("Danny workspace busy: Idle").assertDoesNotExist()
    }

    @Test
    fun `indicator shows description when activity is in flight`() {
        composeTestRule.setContent {
            MaterialTheme {
                InFlightIndicator(
                    state =
                        InFlightState(
                            streamingRequestIds = setOf("req-1"),
                            runningAgentIds = setOf("agent-1"),
                        ),
                )
            }
        }
        composeTestRule
            .onNodeWithContentDescription("Danny workspace busy: 1 chat stream, 1 Expert")
            .assertExists()
    }
}
