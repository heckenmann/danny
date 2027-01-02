/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMultiModalInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.CanvasPort
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceMutation
import de.heckenmann.danny.protocol.WorkspaceMutationOutcome
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import de.heckenmann.danny.ui.CompletionIdlingResource
import de.heckenmann.danny.ui.awaitCompletion
import de.heckenmann.danny.ui.modal.ComposeConfirmationModal
import de.heckenmann.danny.ui.modal.ComposeModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Checks that large real panel listings are lazily composed and do not request the host's workspace path. */
class WorkspaceVirtualizedFilesTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `select all indexes metadata once while progress remains responsive`() {
        val reads = AtomicInteger()
        val release = CountDownLatch(1)
        val files =
            object : AbstractList<WorkspaceFile>() {
                override val size = 10_000

                override fun get(index: Int): WorkspaceFile {
                    if (reads.incrementAndGet() == 1) assertTrue(release.await(10, TimeUnit.SECONDS))
                    return WorkspaceFile("$index", "$index.txt", "$index.txt", "text/plain", 5, null, "", "")
                }
            }
        val sources = files.indices.associate { workspaceFileSelectionKey("$it.txt") to WorkspaceMutationSource.File("$it") }
        val selected = WorkspaceBrowserSelection.all(sources.keys.toList()).keys
        val roots = workspaceSelectionRoots(sources, selected)
        val progress = mutableStateOf(1L)
        try {
            composeTestRule.setContent {
                val job = WorkspaceDownload("job", "new.txt", WorkspaceDownloadState.DOWNLOADING, progress.value)
                val counts =
                    rememberResultCounts(
                        selected,
                        roots,
                        files,
                        listOf(WorkspaceTransferRow("new.txt", null, job.id)),
                        mapOf(
                            job.id to job,
                        ),
                    )
                Text("Selected ${counts.selected}, visible ${counts.visible}")
            }
            composeTestRule.waitUntil(5_000) { reads.get() == 1 }
            composeTestRule.runOnIdle { progress.value = 42L }
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithText("Selected 0, visible 42").fetchSemanticsNodes().isNotEmpty()
            }
        } finally {
            release.countDown()
        }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText("Selected 50000, visible 42").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.runOnIdle { progress.value = 99L }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText("Selected 50000, visible 99").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(files.size, reads.get())
    }

    @Test
    fun `a long folder exposes distant rows only after scrolling to them`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val loaded = CompletionIdlingResource("long workspace listing")
        every { workspace.listFiles() } answers {
            loaded.complete()
            List(200) { index ->
                val name = "file${index + 1}.txt"
                WorkspaceFile("id-$index", name, name, "text/plain", 123, "sha", "now", "now")
            }
        }
        every { workspace.listDirectories() } returns emptyList()
        every { workspace.activeDownloads() } returns emptyList()
        every { workspace.addDownloadListener(any()) } returns AutoCloseable {}
        every { workspace.addListener(any()) } returns AutoCloseable {}

        composeTestRule.awaitCompletion(loaded) {
            composeTestRule.setContent {
                MaterialTheme {
                    Box(Modifier.size(480.dp, 420.dp)) {
                        FilesPanel(
                            workspace,
                            mockk<CanvasPort>(relaxed = true),
                            ComposeModalRequester {},
                            mockk<ActivityPort>(relaxed = true),
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithText("file1.txt").assertIsDisplayed()
        composeTestRule.onNodeWithText("file200.txt").assertDoesNotExist()
        composeTestRule.onNodeWithTag("workspace-file-results").performScrollToIndex(199)
        composeTestRule
            .onNodeWithText("file200.txt")
            .assertIsDisplayed()
            .performClick()
            .assertIsSelected()
        composeTestRule.onNodeWithContentDescription("Sort workspace files").performClick()
        composeTestRule.onNodeWithText("Name, ascending").performClick()
        composeTestRule.onNodeWithTag("workspace-file-results").performScrollToIndex(0)
        composeTestRule.onNodeWithText("file200.txt").assertIsDisplayed()
        composeTestRule.onNodeWithText("file1.txt").assertDoesNotExist()
        verify(exactly = 0) { workspace.workspaceRoot() }
    }

    @Test
    fun `pointer and keyboard select groups and delete only after one batch confirmation`() {
        val port = mockk<WorkspaceFilePort>(relaxed = true)
        val requests = mutableListOf<ComposeModal>()
        val refreshed = CompletionIdlingResource("confirmed batch delete")
        val files =
            listOf("alpha", "beta", "gamma").map { id ->
                WorkspaceFile(id, "$id.txt", "$id.txt", "text/plain", 10, null, "now", "now")
            }
        val deletes = files.map { WorkspaceMutation.Delete(WorkspaceMutationSource.File(it.id)) }
        every { port.applyMutations(deletes) } returns List(files.size) { WorkspaceMutationOutcome.Applied(null) }
        composeTestRule.setContent {
            MaterialTheme {
                Box(Modifier.size(480.dp, 420.dp)) {
                    WorkspaceFileResults(
                        listing = WorkspaceBrowserListing(emptyList(), files),
                        visibleFiles = files,
                        currentDirectory = "",
                        downloads = emptyList(),
                        crossFolderSearch = false,
                        downloadControls = WorkspaceDownloadControls({ true }, { _, _, _ -> }),
                        sort = WorkspaceBrowserSort(),
                        workspaceFileService = port,
                        modalRequester = ComposeModalRequester { requests += it },
                        refresh = { refreshed.complete() },
                        setStatus = {},
                        onOpenDirectory = {},
                        onOpenCanvas = {},
                        onImportSvg = {},
                        onSaveAs = null,
                    )
                }
            }
        }

        val alpha = composeTestRule.onNodeWithText("alpha.txt")
        val beta = composeTestRule.onNodeWithText("beta.txt")
        alpha.performSemanticsAction(SemanticsActions.RequestFocus)
        alpha.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.A) } }
        alpha.assertIsSelected()
        beta.assertIsSelected()
        composeTestRule.onNodeWithText("3 selected · 30 B").assertIsDisplayed()

        alpha.performKeyInput { pressKey(Key.Delete) }
        val confirmation = composeTestRule.runOnIdle { requests.single() as ComposeConfirmationModal }
        assertEquals("Delete selected items?", confirmation.title)
        verify(exactly = 0) { port.applyMutations(any()) }
        composeTestRule.awaitCompletion(refreshed, confirmation.onConfirm)
        verify(exactly = 1) { port.applyMutations(deletes) }
        alpha.performKeyInput { pressKey(Key.Escape) }
        alpha.assertIsNotSelected()
        beta.assertIsNotSelected()

        assertPointerRangeSelection()
    }

    private fun assertPointerRangeSelection() {
        val alpha = composeTestRule.onNodeWithText("alpha.txt")
        val beta = composeTestRule.onNodeWithText("beta.txt")
        alpha.performClick()
        val gamma = composeTestRule.onNodeWithText("gamma.txt")
        gamma.performMultiModalInput {
            key { keyDown(Key.CtrlLeft) }
            mouse { click() }
            key { keyUp(Key.CtrlLeft) }
        }
        alpha.assertIsSelected()
        beta.assertIsNotSelected()
        gamma.assertIsSelected()

        alpha.performMultiModalInput {
            key { keyDown(Key.ShiftLeft) }
            mouse { click() }
            key { keyUp(Key.ShiftLeft) }
        }
        alpha.assertIsSelected()
        beta.assertIsSelected()
        gamma.assertIsSelected()
    }

    @Test
    fun `keyboard copy remains available through the paste button in an empty destination`() {
        val port = mockk<WorkspaceFilePort>(relaxed = true)
        val refreshed = CompletionIdlingResource("paste into empty workspace folder")
        val current = mutableStateOf("")
        val item = WorkspaceFile("fixture", "fixture.txt", "fixture.txt", "text/plain", 10, null, "now", "now")
        val expected = listOf(WorkspaceMutation.Transfer(WorkspaceMutationSource.File(item.id), "empty", move = false))
        every { port.applyMutations(expected) } returns listOf(WorkspaceMutationOutcome.Applied("empty/fixture.txt"))

        composeTestRule.setContent {
            MaterialTheme {
                Box(Modifier.size(480.dp, 420.dp)) {
                    val files = if (current.value.isEmpty()) listOf(item) else emptyList()
                    WorkspaceFileResults(
                        listing = WorkspaceBrowserListing(emptyList(), files),
                        visibleFiles = files,
                        currentDirectory = current.value,
                        downloads = emptyList(),
                        crossFolderSearch = false,
                        downloadControls = WorkspaceDownloadControls({ true }, { _, _, _ -> }),
                        sort = WorkspaceBrowserSort(),
                        workspaceFileService = port,
                        modalRequester = ComposeModalRequester {},
                        refresh = { refreshed.complete() },
                        setStatus = {},
                        onOpenDirectory = { current.value = it },
                        onOpenCanvas = {},
                        onImportSvg = {},
                        onSaveAs = null,
                    )
                }
            }
        }

        val file = composeTestRule.onNodeWithText("fixture.txt")
        file.performSemanticsAction(SemanticsActions.RequestFocus)
        file.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.A)
                pressKey(Key.C)
            }
        }
        composeTestRule.runOnIdle { current.value = "empty" }
        composeTestRule.onNodeWithText("This folder is empty").assertIsDisplayed()
        val paste = composeTestRule.onNodeWithText("Paste here").assertIsDisplayed()
        verify(exactly = 0) { port.applyMutations(any()) }
        composeTestRule.awaitCompletion(refreshed) { paste.performClick() }
        verify(exactly = 1) { port.applyMutations(expected) }
    }
}
