/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.WorkspaceFile
import org.junit.Test
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Exercises ordering and size formatting used in the actual file browser rows. */
class WorkspaceFileDisplayTest {
    @Test
    fun `metadata copy format retains the complete sha256`() {
        val file =
            WorkspaceFile(
                "f1",
                "data/notes.txt",
                "notes.txt",
                "text/plain",
                12,
                "a".repeat(64),
                "now",
                "now",
            )

        assertEquals(
            "path=data/notes.txt\nmimeType=text/plain\nsizeBytes=12\nsha256=${"a".repeat(64)}",
            file.toClipboardMetadata(),
        )
    }

    @Test
    fun `modification times compare by instant with variable fractional precision`() {
        val zero = workspaceFileTimestamp("2026-12-22T11:00:00Z")
        val later = workspaceFileTimestamp("2026-12-22T11:00:00.1Z")
        assertTrue(requireNotNull(zero) < requireNotNull(later))
        assertEquals("", formatWorkspaceFileTimestamp("unknown"))
    }

    @Test
    fun `sorting metadata never mixes folders with files or loses natural tie breaks`() {
        val files =
            listOf(
                WorkspaceFile("a", "file10.txt", "file10.txt", "text/plain", 5, "sha", "now", "2026-03-01T10:00:00Z"),
                WorkspaceFile("b", "file2.txt", "file2.txt", "text/plain", 5, "sha", "now", "2026-12-01T10:00:00Z"),
                WorkspaceFile("c", "a.pdf", "a.pdf", "application/pdf", 20, "sha", "now", "2026-04-01T10:00:00Z"),
            )
        val size = WorkspaceBrowserSort().select(WorkspaceSortColumn.SIZE)
        val listing = browseWorkspaceFiles(files, "", listOf("folder10", "folder2"), size)
        assertEquals(listOf("folder2", "folder10"), listing.directories.map { it.name })
        assertEquals(listOf("b", "a", "c"), listing.files.map { it.id })
        assertEquals(listOf("c", "b", "a"), files.sortedWith(size.select(WorkspaceSortColumn.SIZE).files).map { it.id })
        assertEquals(listOf("a", "c", "b"), files.sortedWith(size.select(WorkspaceSortColumn.MODIFIED).files).map { it.id })
        assertEquals(listOf("c", "b", "a"), files.sortedWith(size.select(WorkspaceSortColumn.TYPE).files).map { it.id })
    }

    @Test
    fun `workspace navigation keeps forward visits until a new folder is opened`() {
        val history = WorkspaceLocationHistory().open("a").open("a/b")
        val previous = history.back()
        assertEquals("a", previous.current)
        assertTrue(previous.canGoForward)
        assertEquals("a/b", previous.forward().current)

        val branched = previous.open("other")
        assertFalse(branched.canGoForward)
        assertEquals("a", branched.back().current)
        assertEquals(
            "",
            branched
                .back()
                .back()
                .back()
                .current,
        )
    }

    @Test
    fun `numbers sort by magnitude even when too large for integers`() {
        val filenames = listOf("file10", "file02", "file100000000000000000000", "File1", "file2")
        assertEquals(
            listOf("File1", "file2", "file02", "file10", "file100000000000000000000"),
            filenames.sortedWith(workspaceNaturalNameOrder),
        )
    }

    @Test
    fun `decimal sizes use the locale and at most one fractional digit`() {
        assertEquals("723 B", formatWorkspaceFileSize(723, Locale.US))
        assertEquals("18.4 KB", formatWorkspaceFileSize(18_420, Locale.US))
        assertEquals("7,2 MB", formatWorkspaceFileSize(7_200_000, Locale.GERMANY))
        assertEquals("3 GB", formatWorkspaceFileSize(3_000_000_000, Locale.US))
    }
}
