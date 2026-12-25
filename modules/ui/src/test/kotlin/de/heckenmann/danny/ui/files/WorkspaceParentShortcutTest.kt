/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.CompletionIdlingResource
import de.heckenmann.danny.ui.awaitCompletion
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test

/** Verifies that keyboard navigation shares the visible folder history without taking search input. */
class WorkspaceParentShortcutTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `alt up from results navigates to the parent and preserves back history`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val loaded = CompletionIdlingResource("workspace folders")
        every { workspace.listFiles() } answers {
            loaded.complete()
            emptyList()
        }
        every { workspace.listDirectories() } returns listOf("reports", "reports/annual", "reports/annual/archive")
        every { workspace.activeDownloads() } returns emptyList()
        every { workspace.addDownloadListener(any()) } returns AutoCloseable {}
        every { workspace.addListener(any()) } returns AutoCloseable {}
        compose.awaitCompletion(loaded) {
            compose.setContent {
                MaterialTheme {
                    FilesPanel(workspace, mockk(relaxed = true), ComposeModalRequester {}, mockk(relaxed = true))
                }
            }
        }
        compose.onNodeWithContentDescription("Open folder reports").performClick()
        compose.onNodeWithContentDescription("Open folder annual").performClick()

        // Search is outside the results and must not navigate.
        compose.onNodeWithText("Search files").performClick().assertIsFocused().performKeyInput {
            withKeyDown(Key.AltLeft) { pressKey(Key.DirectionUp) }
        }
        compose.onNodeWithContentDescription("Open folder archive").assertExists()

        // The same keystroke from a folder row opens its containing folder's parent.
        val archive = compose.onNodeWithText("archive")
        archive.performSemanticsAction(SemanticsActions.RequestFocus)
        archive.assertIsFocused().performKeyInput {
            withKeyDown(Key.AltLeft) { pressKey(Key.DirectionUp) }
        }
        compose.onNodeWithContentDescription("Open folder annual").assertExists()
        compose.onNodeWithContentDescription("Open folder archive").assertDoesNotExist()
        compose.onNodeWithContentDescription("Previous workspace folder").performClick()
        compose.onNodeWithContentDescription("Open folder archive").assertExists()
    }
}
