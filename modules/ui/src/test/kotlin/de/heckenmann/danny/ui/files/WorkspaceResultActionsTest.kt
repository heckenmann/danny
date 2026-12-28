/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMultiModalInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceMutation
import de.heckenmann.danny.protocol.WorkspaceMutationOutcome
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import de.heckenmann.danny.ui.CompletionIdlingResource
import de.heckenmann.danny.ui.awaitCompletion
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModal
import de.heckenmann.danny.ui.modal.ComposeModalHost
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

/** Exercises import and file actions through rendered workspace rows. */
class WorkspaceResultActionsTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `metadata filter dialog rejects inverted size bounds and applies valid settings`() {
        val modal = mutableStateOf<ComposeContentModal?>(null)
        val filters = mutableStateOf(WorkspaceMetadataFilters())
        composeTestRule.setContent {
            MaterialTheme {
                WorkspaceMetadataFilterButton(filters.value, ComposeModalRequester { modal.value = it as ComposeContentModal }) {
                    filters.value = it
                }
                modal.value?.content { modal.value = null }
            }
        }

        composeTestRule.onNodeWithContentDescription("Filter workspace file metadata").performClick()
        composeTestRule.onNodeWithText("File extension").performTextReplacement(".PDF")
        composeTestRule.onNodeWithText("Minimum size (B)").performTextReplacement("10")
        composeTestRule.onNodeWithText("Maximum size (B)").performTextReplacement("5")
        composeTestRule.onNodeWithText("Modified from (YYYY-MM-DD)").performTextReplacement("2026-12-03")
        composeTestRule.onNodeWithText("Modified through (YYYY-MM-DD)").performTextReplacement("2026-12-02")
        composeTestRule.onNodeWithText("Maximum size must be at least the minimum size.").assertIsDisplayed()
        composeTestRule.onNodeWithText("Apply filters").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Maximum size (B)").performTextReplacement("20")
        composeTestRule.onNodeWithText("Modified through (YYYY-MM-DD)").performTextReplacement("2026-12-03")
        composeTestRule.onNodeWithText("Apply filters").performClick()
        composeTestRule.runOnIdle {
            assertEquals(
                WorkspaceMetadataFilters(
                    extension = "PDF",
                    minimumBytes = 10,
                    maximumBytes = 20,
                    modifiedSince = java.time.LocalDate.parse("2026-12-03"),
                    modifiedThrough = java.time.LocalDate.parse("2026-12-03"),
                ),
                filters.value,
            )
        }
    }

    @Test
    fun `breadcrumb drop targets carry the full relative destination`() {
        var destination: String? = null
        composeTestRule.setContent {
            MaterialTheme {
                WorkspaceBreadcrumbs("reports/weekly", { destination = it }) { path ->
                    Modifier.testTag("drop:$path")
                }
            }
        }
        composeTestRule.onNodeWithTag("drop:").assertIsDisplayed()
        composeTestRule.onNodeWithTag("drop:reports/weekly").assertIsDisplayed()
        composeTestRule.onNodeWithTag("drop:reports").performClick()
        composeTestRule.runOnIdle { assertEquals("reports", destination) }
    }

    @Test
    fun `pending import occupies a row and exposes cancellation`() {
        var cancellations = 0
        composeTestRule.setContent {
            MaterialTheme {
                WorkspaceFileResults(
                    listing = WorkspaceBrowserListing(emptyList(), emptyList()),
                    visibleFiles = emptyList(),
                    currentDirectory = "",
                    downloads = emptyList(),
                    pendingImports = listOf(WorkspacePendingImport(0, "", "draft.txt", 2, 4)),
                    onCancelImport = { cancellations++ },
                    crossFolderSearch = false,
                    downloadControls = WorkspaceDownloadControls({ true }, { _, _, _ -> }),
                    sort = WorkspaceBrowserSort(),
                    workspaceFileService = mockk(relaxed = true),
                    modalRequester = ComposeModalRequester {},
                    refresh = {},
                    setStatus = {},
                    onOpenDirectory = {},
                    onOpenCanvas = {},
                    onImportSvg = {},
                    onSaveAs = null,
                )
            }
        }
        composeTestRule.onNodeWithText("draft.txt").assertIsDisplayed()
        composeTestRule.onNodeWithText("2 B / 4 B").assertIsDisplayed()
        composeTestRule.onNodeWithText("This folder is empty").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Cancel imports").performClick()
        composeTestRule.runOnIdle { assertEquals(1, cancellations) }
    }

    @Test
    fun `file context menu requests rename on right click`() {
        val requests = mutableListOf<ComposeModal>()
        val file = WorkspaceFile("report", "report.txt", "report.txt", "text/plain", 10, null, "now", "now")
        val port = mockk<WorkspaceFilePort>(relaxed = true)
        val mutation = WorkspaceMutation.Transfer(WorkspaceMutationSource.File("report"), "", false, "report copy.txt")
        val refreshed = CompletionIdlingResource("file duplicate")
        every { port.applyMutations(listOf(mutation)) } returns listOf(WorkspaceMutationOutcome.Applied("report copy.txt"))
        composeTestRule.setContent {
            MaterialTheme {
                WorkspaceFileResults(
                    listing = WorkspaceBrowserListing(emptyList(), listOf(file)),
                    visibleFiles = listOf(file),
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
        composeTestRule.onNodeWithText("report.txt").performMultiModalInput { mouse { rightClick() } }
        composeTestRule.awaitCompletion(refreshed) { composeTestRule.onNodeWithText("Duplicate").performClick() }
        verify(exactly = 1) { port.applyMutations(listOf(mutation)) }
        composeTestRule.onNodeWithText("report.txt").performMultiModalInput { mouse { rightClick() } }
        composeTestRule.onNodeWithText("Rename").performClick()
        composeTestRule.runOnIdle { assertEquals("Rename file", (requests.single() as ComposeContentModal).title) }
    }

    @Test
    fun `folder context menu opens rename on right click`() {
        val requests = mutableListOf<ComposeModal>()
        val port = mockk<WorkspaceFilePort>(relaxed = true)
        val mutation = WorkspaceMutation.Transfer(WorkspaceMutationSource.Directory("reports"), "", false, "reports copy")
        val refreshed = CompletionIdlingResource("folder duplicate")
        every { port.applyMutations(listOf(mutation)) } returns listOf(WorkspaceMutationOutcome.Applied("reports copy"))
        composeTestRule.setContent {
            MaterialTheme {
                WorkspaceFileResults(
                    listing = WorkspaceBrowserListing(listOf(WorkspaceDirectoryEntry("reports", "reports")), emptyList()),
                    visibleFiles = emptyList(),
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
        composeTestRule.onNodeWithText("reports").performMultiModalInput { mouse { rightClick() } }
        composeTestRule.awaitCompletion(refreshed) { composeTestRule.onNodeWithText("Duplicate").performClick() }
        verify(exactly = 1) { port.applyMutations(listOf(mutation)) }
        composeTestRule.onNodeWithText("reports").performMultiModalInput { mouse { rightClick() } }
        composeTestRule.onNodeWithText("Rename").performClick()
        composeTestRule.runOnIdle { assertEquals("Rename folder", (requests.single() as ComposeContentModal).title) }
    }

    @Test
    fun `F2 opens rename for the selected folder`() {
        val modal = mutableStateOf<ComposeContentModal?>(null)
        val port = mockk<WorkspaceFilePort>(relaxed = true)
        val mutation = WorkspaceMutation.Rename(WorkspaceMutationSource.Directory("reports"), "archive")
        val refreshed = CompletionIdlingResource("folder rename")
        every { port.applyMutations(listOf(mutation)) } returns listOf(WorkspaceMutationOutcome.Applied("archive"))
        val directory = WorkspaceDirectoryEntry("reports", "reports")
        composeTestRule.setContent {
            MaterialTheme {
                WorkspaceFileResults(
                    listing = WorkspaceBrowserListing(listOf(directory), emptyList()),
                    visibleFiles = emptyList(),
                    currentDirectory = "",
                    downloads = emptyList(),
                    crossFolderSearch = false,
                    downloadControls = WorkspaceDownloadControls({ true }, { _, _, _ -> }),
                    sort = WorkspaceBrowserSort(),
                    workspaceFileService = port,
                    modalRequester = ComposeModalRequester { modal.value = it as ComposeContentModal },
                    refresh = { refreshed.complete() },
                    setStatus = {},
                    onOpenDirectory = {},
                    onOpenCanvas = {},
                    onImportSvg = {},
                    onSaveAs = null,
                )
                modal.value?.let { active -> ComposeModalHost(active, onDismiss = { modal.value = null }) }
            }
        }
        val row = composeTestRule.onNodeWithText("reports")
        row.performClick()
        row.performSemanticsAction(SemanticsActions.RequestFocus)
        row.performKeyInput { pressKey(Key.F2) }
        composeTestRule.runOnIdle { assertEquals("Rename folder", modal.value?.title) }
        val name = composeTestRule.onNodeWithText("File name")
        name.assertIsFocused().performTextInput("archive")
        name.assertTextContains("archive")
        composeTestRule.awaitCompletion(refreshed) { composeTestRule.onNodeWithText("Rename").performClick() }
        verify(exactly = 1) { port.applyMutations(listOf(mutation)) }
    }
}
