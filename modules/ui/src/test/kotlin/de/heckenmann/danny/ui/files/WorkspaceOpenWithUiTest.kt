/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceFileRead
import de.heckenmann.danny.ui.modal.ComposeConfirmationModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

/** Verifies the real Files menu and explicit consent boundary with a test application chooser. */
class WorkspaceOpenWithUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `open with waits for consent and discards a cancelled copy`() {
        val port = mockk<WorkspaceFilePort>(relaxed = true)
        val file = WorkspaceFile("managed-id", "report.txt", "report.txt", "text/plain", 1, "", "", "")
        val chosenFile = AtomicReference<Path>()
        val requested = AtomicReference<ComposeConfirmationModal>()
        every { port.listFiles() } returns listOf(file)
        every { port.listDirectories() } returns emptyList()
        every { port.activeDownloads() } returns emptyList()
        every { port.openFileRead("managed-id") } returns WorkspaceFileRead("ticket", 1)
        every { port.readFileRange("ticket", 0, 1) } returns byteArrayOf(21)
        every { port.readFileRange("ticket", 1, 1) } returns byteArrayOf()
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalWorkspaceExternalApplication provides
                        WorkspaceExternalApplication { path, _ ->
                            assertContentEquals(byteArrayOf(21), Files.readAllBytes(path))
                            chosenFile.set(path)
                            WorkspaceExternalOpenResult.CANCELLED
                        },
                ) {
                    FilesPanel(
                        port,
                        mockk(relaxed = true),
                        ComposeModalRequester { requested.set(assertIs<ComposeConfirmationModal>(it)) },
                        mockk(relaxed = true),
                    )
                }
            }
        }
        val actions = compose.onNodeWithContentDescription("File actions for report.txt")
        compose.waitUntil(5_000) { runCatching { actions.assertExists() }.isSuccess }
        actions.performClick()
        compose.onNodeWithText("Open with…").performClick()
        assertEquals("Choose application", requested.get().confirmDescription)
        verify(exactly = 0) { port.openFileRead(any()) }
        compose.runOnIdle { requested.get().onConfirm() }
        val cancelled = compose.onNodeWithText("Open with cancelled.")
        compose.waitUntil(5_000) { runCatching { cancelled.assertExists() }.isSuccess }
        assertFalse(Files.exists(chosenFile.get().parent))
        verify(exactly = 1) { port.closeFileRead("ticket") }
    }
}
