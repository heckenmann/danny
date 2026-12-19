/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

@file:Suppress("ktlint:standard:no-wildcard-imports", "FunctionName")

package de.heckenmann.danny.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithText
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
 * Tests for the Markdown-to-Compose renderer.
 */
class ComposeMarkdownTest {
    @get:Rule
    val composeTestRule: ComposeContentTestRule = ImmediateMarkdownComposeRule()

    /**
     * The test rule configures synchronous Markdown parsing, so Compose idling is sufficient.
     */
    private fun waitForMarkdownParsing() {
        composeTestRule.waitForIdle()
    }

    @Test
    fun `markdown renders heading paragraph code block and list`() {
        composeTestRule.setContent {
            MaterialTheme {
                ComposeMarkdown(
                    markdown =
                        """
                        # Title

                        Some **bold** text.

                        ```kotlin
                        println("hi")
                        ```

                        - one
                        - two
                        """.trimIndent(),
                )
            }
        }
        waitForMarkdownParsing()
        composeTestRule.onNodeWithText("Title").assertExists()
        composeTestRule.onNodeWithText("Some bold text.").assertExists()
        composeTestRule.onNodeWithText("println(\"hi\")").assertExists()
        composeTestRule.onNodeWithText("one").assertExists()
        composeTestRule.onNodeWithText("two").assertExists()
    }

    @Test
    fun `ordered list renders with start number`() {
        composeTestRule.setContent {
            MaterialTheme {
                ComposeMarkdown(
                    markdown =
                        """
                        3. first
                        4. second
                        """.trimIndent(),
                )
            }
        }
        waitForMarkdownParsing()
        composeTestRule.onNodeWithText("first").assertExists()
        composeTestRule.onNodeWithText("second").assertExists()
    }

    @Test
    fun `markdown renders link text`() {
        composeTestRule.setContent {
            MaterialTheme {
                ComposeMarkdown("[link](https://example.com)")
            }
        }
        waitForMarkdownParsing()
        composeTestRule.onNodeWithText("link").assertExists()
    }
}
