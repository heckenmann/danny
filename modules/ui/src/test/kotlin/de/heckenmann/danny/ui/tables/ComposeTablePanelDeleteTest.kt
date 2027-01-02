/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.tables

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.protocol.DirectoryGrantAdministrationPort
import de.heckenmann.danny.protocol.DirectoryGrantOrigin
import de.heckenmann.danny.protocol.DirectoryGrantView
import de.heckenmann.danny.protocol.GrantedDirectoryBrowserEntry
import de.heckenmann.danny.protocol.GrantedDirectoryBrowserPort
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceTableColumn
import de.heckenmann.danny.protocol.WorkspaceTableContent
import de.heckenmann.danny.protocol.WorkspaceTableEntry
import de.heckenmann.danny.protocol.WorkspaceTableImportPort
import de.heckenmann.danny.protocol.WorkspaceTableImportPreview
import de.heckenmann.danny.protocol.WorkspaceTablePort
import de.heckenmann.danny.protocol.WorkspaceTableView
import de.heckenmann.danny.ui.modal.ComposeModal
import de.heckenmann.danny.ui.modal.ComposeModalHost
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Drives the real table panel and modal before allowing a destructive request to reach the port. */
class ComposeTablePanelDeleteTest {
    @get:Rule
    val compose = createComposeRule()

    private val saved =
        WorkspaceTableView(
            "table-1",
            "revision-1",
            WorkspaceTableContent("Plan", listOf(WorkspaceTableColumn("Task", null)), listOf(listOf("Example"))),
        )
    private val state = TablePanelState().apply { open(this@ComposeTablePanelDeleteTest.saved) }
    private val port =
        mockk<WorkspaceTablePort> {
            every { open(saved.id) } answers { saved }
            every { delete(saved.id, saved.revision) } just runs
        }

    @Test
    fun `unsaved changes prompt aligns its message and actions with the modal title`() {
        render()
        compose.onNodeWithText("Add row").performClick()
        compose.onNodeWithText("New").performClick()
        compose.onNodeWithText("Danny table").performClick()
        assertGaps("Unsaved table changes", "Save your changes before switching tables?", "Save and switch", "Discard and switch", "Cancel")
    }

    private fun assertGaps(
        title: String,
        message: String,
        vararg actions: String,
    ) {
        // Check the real content edges rather than the spacing between children.
        val frame = compose.onNodeWithTag("Internal modal").getUnclippedBoundsInRoot()

        fun bounds(label: String) = compose.onNodeWithText(label).getUnclippedBoundsInRoot()
        for (label in listOf(title, message)) assertEquals(frame.left + 22.dp, bounds(label).left)
        val end = frame.right - 10.dp
        assertTrue(actions.map(::bounds).all { it.left >= frame.left + 22.dp && it.right <= end && it.bottom <= frame.bottom - 8.dp })
    }

    @Test
    fun `cancel keeps the table while confirmation removes only the named revision`() {
        render()
        compose.onNodeWithText("Delete").performClick()
        assertGaps("Delete table?", "Permanently delete \"Plan\" from this workspace?", "Cancel", "Delete table")
        // Opening and cancelling the actual dialog must not call the destructive operation.
        verify(exactly = 0) { port.delete(any(), any()) }
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Delete table?").assertDoesNotExist()
        verify(exactly = 0) { port.delete(any(), any()) }
        compose.runOnIdle { assertEquals(saved, state.saved) }

        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete table").performClick()
        compose.waitUntil(5_000) { state.saved == null && state.status == "Table deleted." }
        verify(exactly = 1) { port.delete(saved.id, saved.revision) }
        compose.onNodeWithText("Table deleted.").assertExists()
    }

    @Test
    fun `a newer table revision invalidates the open confirmation`() {
        render()
        compose.onNodeWithText("Delete").performClick()
        val newer = saved.copy(revision = "revision-2", content = saved.content.copy(name = "Updated plan"))
        // Simulate the real refresh path delivering a save while the confirmation remains open.
        compose.runOnIdle { state.refresh(saved, newer) }
        compose.onNodeWithText("Delete table").performClick()
        compose.onNodeWithText("Delete table?").assertDoesNotExist()
        verify(exactly = 0) { port.delete(any(), any()) }
        compose.runOnIdle {
            assertEquals(newer, state.saved)
            state.edit { it.copy(name = "Unsaved") }
        }
        compose.onNodeWithText("Delete").assertIsNotEnabled()
    }

    @Test
    fun `copy preview cancels or creates separately without changing a dirty draft`() {
        val importer =
            mockk<WorkspaceTableImportPort> {
                every { previewManagedTable(saved.id) } returns
                    WorkspaceTableImportPreview("lease", 1, 1, listOf("Task"), listOf(listOf("Imported sample")))
                every { cancelTableImport("lease") } just runs
                every { confirmTableImport("lease", "New copy") } returns WorkspaceTableEntry("copy-id", "New copy.table")
            }
        state.edit { it.copy(name = "Unsaved") }
        render(importer)
        openCopyPreview()
        compose.onNodeWithText("Imported sample").assertExists()
        // The real preview must not publish until the separate confirmation action.
        verify(exactly = 0) { importer.confirmTableImport(any(), any()) }
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntil(5_000) { !state.busy }
        verify(exactly = 1) { importer.cancelTableImport("lease") }
        verify(exactly = 0) { importer.confirmTableImport(any(), any()) }

        openCopyPreview()
        compose.onNodeWithText("Create table copy").assertIsNotEnabled()
        val nameInput = compose.onNodeWithText("New table name")
        nameInput.performTextInput("bad/name")
        compose.onNodeWithText("Create table copy").assertIsNotEnabled()
        verify(exactly = 0) { importer.confirmTableImport(any(), any()) }
        nameInput.performTextReplacement("New copy")
        compose.onNodeWithText("Create table copy").performClick()
        compose.waitUntil(5_000) { state.status.startsWith("Imported New copy.table.") }
        verify(exactly = 1) { importer.confirmTableImport("lease", "New copy") }
        compose.runOnIdle {
            assertEquals(saved, state.saved)
            assertEquals("Unsaved", state.draft?.name)
        }
    }

    @Test
    fun `workbook picker requires a supported worksheet before confirming a new copy`() {
        val initial =
            WorkspaceTableImportPreview(
                "first-lease",
                0,
                0,
                emptyList(),
                emptyList(),
                listOf("First", "Second"),
                null,
                listOf("Initial worksheet warning"),
            )
        val selected =
            initial.copy(
                id = "second-lease",
                rowCount = 1,
                columnCount = 1,
                headers = listOf("Column"),
                rows = listOf(listOf("Selected sample")),
                selectedSheet = "Second",
                warnings = listOf("Selected worksheet warning"),
            )
        val importer =
            mockk<WorkspaceTableImportPort> {
                every { previewManagedTable("book-id") } returns initial
                every { selectTableImportSheet("first-lease", "Second") } returns selected
                every { confirmTableImport("second-lease", "New copy") } returns WorkspaceTableEntry("copy-id", "New copy.table")
                every { cancelTableImport("second-lease") } just runs
            }
        render(
            importer,
            listOf(
                workspaceFile("book-id", "reports/Inventory.bin"),
                workspaceFile("ods-id", "reports/Reference.ODS"),
                workspaceFile("note-id", "reports/Notes.txt"),
                workspaceFile("outside-id", "elsewhere/Other.table"),
            ),
        )
        openCopyPreview("reports/Inventory.bin", verifyAllFiles = true)
        compose.onNodeWithText("Initial worksheet warning").assertExists()
        compose.onNodeWithText("New table name").performTextInput("New copy")
        compose.onNodeWithText("Create table copy").assertIsNotEnabled()
        compose.onNodeWithText("Choose worksheet").performClick()
        compose.onNodeWithText("Second").performClick()
        compose.waitUntil(5_000) { !state.busy }
        compose.onNodeWithText("Selected sample").assertExists()
        compose.onNodeWithText("Selected worksheet warning").assertExists()
        compose.onNodeWithText("Initial worksheet warning").assertDoesNotExist()
        verify(exactly = 0) { importer.confirmTableImport(any(), any()) }
        compose.onNodeWithText("Create table copy").performClick()
        compose.waitUntil(5_000) { state.status.startsWith("Imported New copy.table.") }
        verify(exactly = 1) { importer.confirmTableImport("second-lease", "New copy") }
        verify(exactly = 0) { importer.confirmTableImport("first-lease", any()) }
    }

    @Test
    fun `shared source browses only granted folders and sends the selected relative file for preview`() {
        val grant =
            DirectoryGrantView(
                "grant-1",
                "Project share",
                DirectoryGrantOrigin.CLIENT,
                "Desktop",
                DirectoryAccessMode.READ_ONLY,
                null,
                true,
                null,
            )
        val grants = mockk<DirectoryGrantAdministrationPort> { every { listGrants() } returns listOf(grant) }
        val browser =
            GrantedDirectoryBrowserPort { id, relativePath ->
                assertEquals(grant.id, id)
                if (relativePath.isEmpty()) {
                    listOf(GrantedDirectoryBrowserEntry("reports", true, null))
                } else {
                    assertEquals("reports", relativePath)
                    listOf(
                        GrantedDirectoryBrowserEntry("reports/Inventory.ods", false, 32),
                        GrantedDirectoryBrowserEntry("reports/notes.txt", false, 10),
                    )
                }
            }
        val importer =
            mockk<WorkspaceTableImportPort> {
                every { previewGrantedTable(grant.id, "reports/Inventory.ods") } returns
                    WorkspaceTableImportPreview("grant-preview", 1, 1, listOf("Item"), listOf(listOf("Sample")))
                every { previewGrantedTable(grant.id, "reports/notes.txt") } returns
                    WorkspaceTableImportPreview("grant-preview-misnamed", 1, 1, listOf("Item"), listOf(listOf("Sample")))
                every { cancelTableImport("grant-preview") } just runs
                every { cancelTableImport("grant-preview-misnamed") } just runs
            }
        render(importer, grantedSources = TableGrantedSources(grants, browser))
        compose.onNodeWithText("Import shared file").performClick()
        compose.waitUntil(5_000) { !state.busy }
        compose.onNodeWithText("Project share").performClick()
        awaitVisible("reports")
        compose.onNodeWithText("reports").performClick()
        awaitVisible("Inventory.ods")
        compose.onNodeWithText("notes.txt").assertExists()
        compose.onNodeWithText("Inventory.ods").assertExists()
        compose.onNodeWithText("notes.txt").performClick()
        compose.waitUntil(5_000) { !state.busy }
        compose.onNodeWithText("Sample").assertExists()
        verify(exactly = 1) { importer.previewGrantedTable(grant.id, "reports/notes.txt") }
        verify(exactly = 0) { importer.confirmTableImport(any(), any()) }
    }

    private fun awaitVisible(text: String) {
        compose.waitUntil(5_000) {
            compose
                .onAllNodes(
                    androidx.compose.ui.test
                        .hasText(text),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    private fun openCopyPreview(
        sourcePath: String = "tables/Plan.table",
        verifyAllFiles: Boolean = false,
    ) {
        compose.onNodeWithText("Import from workspace").performClick()
        compose.waitUntil(5_000) { !state.busy }
        if (verifyAllFiles) {
            compose.onNodeWithText("reports/Notes.txt").assertExists()
            compose.onNodeWithText("reports/Inventory.bin").assertExists()
            compose.onNodeWithText("elsewhere/Other.table").assertExists()
            compose.onNodeWithText("reports/Reference.ODS").assertExists()
        }
        compose.onNodeWithText(sourcePath).performClick()
        compose.waitUntil(5_000) { !state.busy }
        compose.onNodeWithText("Import table copy").assertExists()
    }

    private fun workspaceFile(
        id: String,
        path: String,
    ): WorkspaceFile = WorkspaceFile(id, path, path.substringAfterLast('/'), "application/octet-stream", 20, null, "", "")

    private fun render(
        importer: WorkspaceTableImportPort? = null,
        entries: List<WorkspaceFile> = listOf(workspaceFile(saved.id, "tables/Plan.table")),
        grantedSources: TableGrantedSources? = null,
    ) {
        val files =
            mockk<WorkspaceFilePort> {
                every { addListener(any()) } returns AutoCloseable {}
                every { listFiles() } returns entries
            }
        var modal by mutableStateOf<ComposeModal?>(null)
        val requester = ComposeModalRequester { modal = it }
        compose.setContent {
            MaterialTheme {
                Box {
                    TablePanel(port, files, requester, state, importer, grantedSources)
                    ComposeModalHost(modal) { modal = null }
                }
            }
        }
    }
}
