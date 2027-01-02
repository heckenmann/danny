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
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceTableColumn
import de.heckenmann.danny.protocol.WorkspaceTableContent
import de.heckenmann.danny.protocol.WorkspaceTableEntry
import de.heckenmann.danny.protocol.WorkspaceTablePage
import de.heckenmann.danny.protocol.WorkspaceTablePort
import de.heckenmann.danny.protocol.WorkspaceTableView
import de.heckenmann.danny.ui.modal.ComposeModal
import de.heckenmann.danny.ui.modal.ComposeModalHost
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Exercises the panel's observable file events, not just the state transitions in isolation. */
class ComposeTableExternalChangesTest {
    @get:Rule
    val compose = createComposeRule()

    private val saved =
        WorkspaceTableView(
            "original",
            "revision",
            WorkspaceTableContent("Plan", listOf(WorkspaceTableColumn("Task", null)), listOf(listOf("Example"))),
        )
    private val state = TablePanelState().apply { open(this@ComposeTableExternalChangesTest.saved) }
    private val port = mockk<WorkspaceTablePort>()
    private val files = mockk<WorkspaceFilePort>()
    private val listener = slot<() -> Unit>()

    @Test
    fun `a successful row and column save can switch away without a stale warning`() {
        val persisted = AtomicReference(saved)
        every { port.open(saved.id) } answers { persisted.get() }
        every { port.save(saved.id, any(), any()) } answers {
            val current = persisted.get()
            check(secondArg<String>() == current.revision)
            current.copy(revision = current.revision + "-next", content = thirdArg()).also {
                persisted.set(it)
                listener.captured()
            }
        }
        render(reopen = true)
        // Drive two consecutive edits through the toolbar so the second save must use the first receipt.
        for (action in listOf("Add row", "Add column")) {
            compose.onNodeWithText(action).performClick()
            compose.onNodeWithText("Table name • Unsaved").assertExists()
            compose.onNodeWithText("Save").performClick()
            compose.waitUntil(5_000) { !state.busy && !state.dirty }
            compose.onNodeWithText("Table saved.").assertExists()
            compose.runOnIdle { assertEquals(persisted.get(), state.saved) }
        }
        compose.onNodeWithText("New").performClick()
        compose.onNodeWithText("Danny table").performClick()
        // A dirty draft would request a modal instead of opening the new document.
        compose.waitUntil(5_000) { state.saved == null }
    }

    @Test
    fun `switch failure does not resubmit a committed table or claim saving failed`() {
        val persisted = AtomicReference(saved)
        every { port.open(saved.id) } answers { persisted.get() }
        every { port.open("other") } throws IllegalStateException("File no longer available")
        every { port.save(saved.id, saved.revision, any()) } answers {
            saved.copy(content = thirdArg(), revision = "saved").also(persisted::set)
        }
        saveAndSwitch()
        compose.waitUntil(5_000) { !state.busy && !state.dirty }
        compose.onNodeWithText("Table saved. Could not open the selected table.").assertExists()
        compose.runOnIdle { assertEquals(persisted.get(), state.saved) }
        verify(exactly = 1) { port.save(any(), any(), any()) }
    }

    @Test
    fun `a failed save keeps the draft and never opens the destination`() {
        every { port.open(saved.id) } returns saved
        every { port.save(saved.id, saved.revision, any()) } throws IllegalStateException("Conflict")
        saveAndSwitch()
        compose.waitUntil(5_000) { !state.busy && state.status.startsWith("Could not save.") }
        compose.runOnIdle {
            assertTrue(state.dirty)
            assertEquals(2, state.draft?.rows?.size)
        }
        verify(exactly = 0) { port.open("other") }
    }

    private fun saveAndSwitch() {
        every { port.list(0) } returns WorkspaceTablePage(listOf(WorkspaceTableEntry("other", "Other.table")), null)
        render(reopen = true)
        compose.onNodeWithText("Add row").performClick()
        compose.onNodeWithText("Open").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Other.table").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Other.table").performClick()
        compose.onNodeWithText("Save and switch").performClick()
    }

    private fun render(reopen: Boolean = false) {
        every { files.addListener(capture(listener)) } returns AutoCloseable {}
        if (!reopen) every { port.open(saved.id) } throws IllegalStateException("Cannot reopen")
        var modal by mutableStateOf<ComposeModal?>(null)
        compose.setContent {
            MaterialTheme {
                Box {
                    TablePanel(port, files, ComposeModalRequester { modal = it }, state)
                    ComposeModalHost(modal) { modal = null }
                }
            }
        }
    }

    @Test
    fun `a missing clean table closes only after the listing confirms its removal`() {
        val attempts = AtomicInteger()
        val entry = WorkspaceFile(saved.id, "tables/Plan.table", "Plan.table", "application/octet-stream", 20, null, "", "")
        every { files.listFiles() } answers {
            when (attempts.incrementAndGet()) {
                1 -> error("Unavailable")
                2 -> listOf(entry)
                else -> emptyList()
            }
        }
        render()
        // The second event removes an unrelated file; the selected ID still exists.
        compose.waitUntil(5_000) { attempts.get() == 1 }
        compose.runOnIdle { listener.captured() }
        compose.waitUntil(5_000) { attempts.get() == 2 }
        compose.runOnIdle {
            assertEquals(saved, state.saved)
            listener.captured()
        }
        compose.waitUntil(5_000) { state.saved == null }
        assertEquals(3, attempts.get())
        compose.onNodeWithText("Table deleted.").assertExists()
        assertEquals(null, state.draft)
    }

    @Test
    fun `a removed dirty table can be saved as a new document without the deleted ID`() {
        val draft = saved.content.copy(rows = listOf(listOf("Local change")))
        val recovered = WorkspaceTableView("copy", "new", draft)
        state.edit { draft }
        every { files.listFiles() } returns emptyList()
        every { port.save(null, null, draft) } returns recovered
        every { port.open(recovered.id) } returns recovered
        render()
        compose.waitUntil(5_000) { state.saved == null }
        compose.onNodeWithText("This table was deleted elsewhere. Save your draft as a new document.").assertExists()
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5_000) { state.saved == recovered && !state.busy }
        verify(exactly = 1) { port.save(null, null, draft) }
        assertEquals(draft, state.draft)
    }

    @Test
    fun `a delayed removal result cannot close another selection`() {
        val listed = CountDownLatch(1)
        val release = CountDownLatch(1)
        val second = saved.copy(id = "another")
        val refreshed = second.copy(revision = "later", content = second.content.copy(name = "Later"))
        every { files.listFiles() } answers {
            listed.countDown()
            check(release.await(10, TimeUnit.SECONDS))
            emptyList()
        }
        every { port.open(second.id) } returns refreshed
        try {
            render()
            compose.waitUntil(5_000) { listed.count == 0L }
            compose.runOnIdle {
                state.open(second)
                listener.captured()
            }
        } finally {
            release.countDown()
        }
        // Processing the next notification is a barrier for the delayed result.
        compose.waitUntil(5_000) { state.saved == refreshed }
        assertTrue(state.status.isEmpty())
    }
}
