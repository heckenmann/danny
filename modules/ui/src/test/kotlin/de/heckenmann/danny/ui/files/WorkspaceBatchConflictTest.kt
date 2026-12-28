/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.WorkspaceDirectoryReplacementRevision
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceMutation
import de.heckenmann.danny.protocol.WorkspaceMutationOutcome
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import de.heckenmann.danny.protocol.WorkspaceReplacementRevision
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Covers the UI batch policy independently of opening an actual modal. */
class WorkspaceBatchConflictTest {
    @Test
    fun `directory replace retries with the confirmed tree revision`() =
        runBlocking {
            val port = mockk<WorkspaceFilePort>()
            val mutation =
                WorkspaceMutation.Transfer(
                    WorkspaceMutationSource.Directory("source"),
                    "",
                    move = false,
                    requestedName = "target",
                )
            val revision = WorkspaceDirectoryReplacementRevision("target", "tree-digest")
            val conflict = WorkspaceMutationOutcome.Conflict("target", directoryReplacement = revision)
            val retry = mutation.copy(expectedDirectoryDestination = revision)
            val applied = WorkspaceMutationOutcome.Applied("target")
            every { port.applyMutations(listOf(mutation)) } returns listOf(conflict)
            every { port.applyMutations(listOf(retry)) } returns listOf(applied)
            val outcomes = mutableListOf<WorkspaceMutationOutcome>()

            WorkspaceBatchActions().run(port, listOf(mutation), { _, result -> outcomes += result }, {}, {}) { _, observed ->
                assertEquals(conflict, observed)
                WorkspaceConflictDecision.Replace
            }

            assertEquals(listOf<WorkspaceMutationOutcome>(applied), outcomes)
        }

    @Test
    fun `replace retries with the revision from the confirmed collision`() =
        runBlocking {
            val port = mockk<WorkspaceFilePort>()
            val mutation = WorkspaceMutation.Transfer(WorkspaceMutationSource.File("source"), "target", move = false)
            val revision = WorkspaceReplacementRevision("destination", "now", "digest")
            val conflict = WorkspaceMutationOutcome.Conflict("target/source.txt", revision)
            val applied = WorkspaceMutationOutcome.Applied("target/source.txt")
            every { port.applyMutations(listOf(mutation)) } returns listOf(conflict)
            every { port.applyMutations(listOf(mutation.copy(expectedDestination = revision))) } returns listOf(applied)
            val outcomes = mutableListOf<WorkspaceMutationOutcome>()

            WorkspaceBatchActions().run(port, listOf(mutation), { _, result -> outcomes += result }, {}, {}) { _, observed ->
                assertEquals(conflict, observed)
                WorkspaceConflictDecision.Replace
            }

            assertEquals(listOf<WorkspaceMutationOutcome>(applied), outcomes)
        }

    @Test
    fun `keep both retries only the conflict under the explicitly chosen name`() =
        runBlocking {
            val port = mockk<WorkspaceFilePort>()
            val mutations = listOf(transfer("first"), transfer("second"))
            val applied = WorkspaceMutationOutcome.Applied("target/second.txt")
            val retry = mutations.first().copy(requestedName = "first (copy).txt")
            val copied = WorkspaceMutationOutcome.Applied("target/first (copy).txt")
            every { port.applyMutations(mutations) } returns
                listOf(WorkspaceMutationOutcome.Conflict("target/first.txt"), applied)
            every { port.applyMutations(listOf(retry)) } returns listOf(copied)
            val outcomes = mutableMapOf<Int, WorkspaceMutationOutcome>()
            val status = mutableListOf<String>()

            WorkspaceBatchActions().run(port, mutations, { i, outcome -> outcomes[i] = outcome }, {}, { status += it }) { transfer, path ->
                assertEquals(mutations.first(), transfer)
                assertEquals("target/first.txt", path.relativePath)
                WorkspaceConflictDecision.KeepBoth("first (copy).txt")
            }

            assertEquals(mapOf<Int, WorkspaceMutationOutcome>(0 to copied, 1 to applied), outcomes)
            assertTrue(status.single().startsWith("Completed 2 of 2."))
            verify(exactly = 1) { port.applyMutations(mutations) }
            verify(exactly = 1) { port.applyMutations(listOf(retry)) }
        }

    @Test
    fun `cancel remaining leaves completed transfers and avoids presenting the next collision`() =
        runBlocking {
            val port = mockk<WorkspaceFilePort>()
            val mutations = listOf(transfer("first"), transfer("second"), transfer("third"))
            val committed = WorkspaceMutationOutcome.Applied("target/third.txt")
            every { port.applyMutations(mutations) } returns
                listOf(
                    WorkspaceMutationOutcome.Conflict("target/first.txt"),
                    WorkspaceMutationOutcome.Conflict("target/second.txt"),
                    committed,
                )
            val resolved = mutableListOf<String>()
            val outcomes = mutableMapOf<Int, WorkspaceMutationOutcome>()
            val status = mutableListOf<String>()

            WorkspaceBatchActions().run(port, mutations, { i, outcome -> outcomes[i] = outcome }, {}, { status += it }) { _, path ->
                resolved += path.relativePath
                WorkspaceConflictDecision.CancelRemaining
            }

            assertEquals(listOf("target/first.txt"), resolved)
            assertEquals(committed, outcomes[2])
            assertTrue(status.single().contains("Completed 1 of 3."))
            verify(exactly = 1) { port.applyMutations(any()) }
        }

    @Test
    fun `alternate names preserve extensions but do not split directory names or dotfiles`() {
        assertEquals("data (copy).csv", suggestAlternateWorkspaceName("data.csv", directory = false))
        assertEquals(".env (copy)", suggestAlternateWorkspaceName(".env", directory = false))
        assertEquals("logs.old (copy)", suggestAlternateWorkspaceName("logs.old", directory = true))
    }

    private fun transfer(id: String): WorkspaceMutation.Transfer =
        WorkspaceMutation.Transfer(WorkspaceMutationSource.File(id), "target", move = false)
}
