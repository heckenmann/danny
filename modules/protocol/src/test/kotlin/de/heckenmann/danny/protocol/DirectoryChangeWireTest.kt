/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** Covers the typed directory-change stream boundary. */
class DirectoryChangeWireTest {
    @Test
    fun `details and pathless reconciliation survive the wire round trip`() {
        val events =
            listOf(
                DirectoryChangeEvent("grant", "a.txt", DirectoryChangeKind.CREATED),
                DirectoryChangeEvent("grant", "nested/b.txt", DirectoryChangeKind.MODIFIED),
                DirectoryChangeEvent("grant", "c.txt", DirectoryChangeKind.DELETED),
            )
        assertEquals(events, events.toDirectoryChangeBatch().toDirectoryChanges("grant"))
        val reconcile = listOf(DirectoryChangeEvent("grant", null, DirectoryChangeKind.OVERFLOW))
        val batch = reconcile.toDirectoryChangeBatch()
        assertFalse(batch.getChanges(0).hasRelativePath())
        assertEquals(reconcile, batch.toDirectoryChanges("grant"))
    }

    @Test
    fun `scope mismatch and unknown kinds reject the whole notification`() {
        val event = DirectoryChangeEvent("grant", "file.txt", DirectoryChangeKind.MODIFIED)
        val batch = listOf(event).toDirectoryChangeBatch()
        assertFailsWith<IllegalArgumentException> { batch.toDirectoryChanges("different grant") }
        val invalid = batch.toBuilder().setChanges(0, batch.getChanges(0).toBuilder().setKindValue(100)).build()
        assertFailsWith<IllegalArgumentException> { invalid.toDirectoryChanges("grant") }
    }

    @Test
    fun `an oversized notification or reconciliation mixed with detail is invalid`() {
        val event = DirectoryChangeEvent("grant", "file.txt", DirectoryChangeKind.MODIFIED)
        val reconcile = DirectoryChangeEvent("grant", null, DirectoryChangeKind.OVERFLOW)
        assertFailsWith<IllegalArgumentException> { List(DIRECTORY_WATCH_BATCH_LIMIT + 1) { event }.toDirectoryChangeBatch() }
        assertFailsWith<IllegalArgumentException> { listOf(event, reconcile).toDirectoryChangeBatch() }
    }
}
