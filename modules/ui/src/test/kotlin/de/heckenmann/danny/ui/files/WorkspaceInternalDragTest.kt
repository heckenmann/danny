/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceMutation
import de.heckenmann.danny.protocol.WorkspaceMutationOutcome
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorkspaceInternalDragTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `dragging a file onto a folder submits a workspace move`() {
        val port = showWorkspace("target")
        dragTo(compose.onNodeWithContentDescription("Open folder target"))
        verify(timeout = 5_000, exactly = 1) {
            port.applyMutations(listOf(WorkspaceMutation.Transfer(WorkspaceMutationSource.File("note"), "source/target", move = true)))
        }
    }

    @Test
    fun `dragging a file onto the root breadcrumb submits a workspace move`() {
        val port = showWorkspace()
        dragTo(compose.onNodeWithText("Workspace"))
        verify(timeout = 5_000, exactly = 1) {
            port.applyMutations(listOf(WorkspaceMutation.Transfer(WorkspaceMutationSource.File("note"), "", move = true)))
        }
    }

    @Test
    fun `hover opens a folder and dropping after navigation retains the destination`() {
        val port = showWorkspace("target")
        dragTo(compose.onNodeWithContentDescription("Open folder target"), releaseButton = false)
        compose.mainClock.advanceTimeBy(700)
        compose.onNodeWithContentDescription("Open folder target").assertDoesNotExist()
        val openedFolder = compose.onNodeWithText("target")
        openedFolder.assertIsDisplayed().performMouseInput { release() }
        verify(timeout = 5_000, exactly = 1) {
            port.applyMutations(listOf(WorkspaceMutation.Transfer(WorkspaceMutationSource.File("note"), "source/target", move = true)))
        }
    }

    @Test
    fun `escape cancels an active drag before release`() {
        val port = showWorkspace("target")
        val target = compose.onNodeWithContentDescription("Open folder target")
        dragTo(target, releaseButton = false)
        target.performKeyInput { pressKey(Key.Escape) }
        target.performMouseInput { release() }
        compose.runOnIdle { verify(exactly = 0) { port.applyMutations(any()) } }
    }

    @Test
    fun `drop rejects self descendants and same parent for the full selection`() {
        val directory = WorkspaceDragEntry(WorkspaceMutationSource.Directory("work/a"), "work/a")
        val file = WorkspaceDragEntry(WorkspaceMutationSource.File("note"), "work/b/note.txt")
        assertFalse(workspaceDragCanMove(listOf(directory, file), "work/a"))
        assertFalse(workspaceDragCanMove(listOf(directory, file), "work/a/child"))
        assertFalse(workspaceDragCanMove(listOf(directory, file), "work/b"))
        assertFalse(workspaceDragCanMove(listOf(directory), "work"))
        assertTrue(workspaceDragCanMove(listOf(directory, file), "work/archive"))
    }

    private fun showWorkspace(child: String? = null): WorkspaceFilePort {
        val port = mockk<WorkspaceFilePort>(relaxed = true)
        val file = WorkspaceFile("note", "source/note.txt", "note.txt", "text/plain", 10, "digest", "now", "now")
        every { port.listFiles() } returns listOf(file)
        every { port.listDirectories() } returns listOfNotNull("source", child?.let { "source/$it" })
        every { port.applyMutations(any()) } returns listOf(WorkspaceMutationOutcome.Applied("moved/note.txt"))
        compose.setContent {
            MaterialTheme {
                Box(Modifier.size(920.dp, 740.dp)) {
                    FilesPanel(port, mockk(relaxed = true), ComposeModalRequester {}, mockk(relaxed = true))
                }
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("source").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Open folder source").performClick()
        return port
    }

    private fun dragTo(
        target: SemanticsNodeInteraction,
        releaseButton: Boolean = true,
    ) {
        val row = compose.onNodeWithText("note.txt")
        val delta = target.fetchSemanticsNode().boundsInRoot.center - row.fetchSemanticsNode().boundsInRoot.center
        row.performMouseInput {
            val position = center
            moveTo(position)
            press()
            moveTo(position + delta / 2f)
            moveTo(position + delta)
            if (releaseButton) release()
        }
    }
}
