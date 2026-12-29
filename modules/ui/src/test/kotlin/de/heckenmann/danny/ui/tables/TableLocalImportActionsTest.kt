/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.tables

import de.heckenmann.danny.protocol.WorkspaceTableImportPort
import de.heckenmann.danny.protocol.WorkspaceTableImportPreview
import de.heckenmann.danny.protocol.WorkspaceTablePort
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TableLocalImportActionsTest {
    @Test
    fun `chooser cancellation does not stage and selection only requests a preview`(): Unit =
        runBlocking {
            val importer = mockk<WorkspaceTableImportPort>()
            val selected = Path.of("selected.table")
            val state = TablePanelState().apply { newTable() }
            val savedDraft = state.draft
            val dialogs = mutableListOf<Any>()
            val actions = TablePanelActions(mockk<WorkspaceTablePort>(), ComposeModalRequester { dialogs += it }, state, this)
            coEvery { importer.previewLocalTable(selected) } returns
                WorkspaceTableImportPreview("lease", 1, 1, listOf("Column"), listOf(listOf("Value")))

            actions.previewLocalImport(importer, null)
            assertFalse(state.busy)
            assertTrue(dialogs.isEmpty())
            coVerify(exactly = 0) { importer.previewLocalTable(any()) }

            actions.previewLocalImport(importer, selected)
            coroutineContext.job.children
                .toList()
                .joinAll()
            assertEquals("Import table copy", assertIs<ComposeContentModal>(dialogs.single()).title)
            assertEquals(savedDraft, state.draft)
            assertFalse(state.busy)
            coVerify(exactly = 1) { importer.previewLocalTable(selected) }
            verify(exactly = 0) { importer.confirmTableImport(any(), any()) }
        }

    @Test
    fun `failed local preview keeps the draft intact and exposes no local path`(): Unit =
        runBlocking {
            val importer = mockk<WorkspaceTableImportPort>()
            val selected = Path.of("private", "invalid.table")
            val state = TablePanelState().apply { newTable() }
            val draft = state.draft
            val dialogs = mutableListOf<Any>()
            val actions = TablePanelActions(mockk<WorkspaceTablePort>(), ComposeModalRequester { dialogs += it }, state, this)
            coEvery { importer.previewLocalTable(selected) } throws IllegalArgumentException(selected.toString())

            actions.previewLocalImport(importer, selected)
            coroutineContext.job.children
                .toList()
                .joinAll()

            assertEquals("Could not preview the table. Check that the source is valid and still available.", state.status)
            assertEquals(draft, state.draft)
            assertTrue(dialogs.isEmpty())
            assertFalse(state.busy)
            verify(exactly = 0) { importer.confirmTableImport(any(), any()) }
        }
}
