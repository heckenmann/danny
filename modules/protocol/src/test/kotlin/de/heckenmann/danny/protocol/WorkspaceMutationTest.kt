/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class WorkspaceMutationTest {
    @Test
    fun `wire round trip preserves source identity and explicit recursion`() {
        val batch =
            listOf(
                WorkspaceMutation.Transfer(WorkspaceMutationSource.File("id"), "archive", move = true),
                WorkspaceMutation.Transfer(
                    WorkspaceMutationSource.Directory("drafts"),
                    "",
                    move = false,
                    requestedName = "published",
                    expectedDirectoryDestination = WorkspaceDirectoryReplacementRevision("published", "tree-digest"),
                ),
                WorkspaceMutation.Rename(WorkspaceMutationSource.Directory("drafts"), "published"),
                WorkspaceMutation.Delete(WorkspaceMutationSource.Directory("old"), recursive = true),
            )

        assertEquals(batch, Json.decodeFromString<List<WorkspaceMutation>>(Json.encodeToString(batch)))
    }

    @Test
    fun `wire distinguishes already applied items from conflicts and refusals`() {
        val outcomes =
            listOf(
                WorkspaceMutationOutcome.Applied("archive/a.txt"),
                WorkspaceMutationOutcome.Conflict(
                    "archive/b.txt",
                    directoryReplacement = WorkspaceDirectoryReplacementRevision("archive/b.txt", "tree-digest"),
                ),
                WorkspaceMutationOutcome.Rejected(WorkspaceMutationFailure.SOURCE_UNAVAILABLE),
                WorkspaceMutationOutcome.Applied(null),
            )

        assertEquals(outcomes, Json.decodeFromString<List<WorkspaceMutationOutcome>>(Json.encodeToString(outcomes)))
    }
}
