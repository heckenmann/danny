/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Exercises ordering and size formatting used in the actual file browser rows. */
class WorkspaceFileDisplayTest {
    @Test
    fun `unobserved PDF can be checked on demand without treating known invalid files as PDFs`() {
        val file = WorkspaceFile("id", "sample.pdf", "sample.pdf", "application/octet-stream", 1024, null, "", "")
        assertTrue(file.isPreviewablePdf())
        assertFalse(file.copy(sha256 = "observed").isPreviewablePdf())
        assertFalse(file.copy(sizeBytes = 33L * 1024 * 1024).isPreviewablePdf())
        assertFalse(file.copy(relativePath = "notes.txt").isPreviewablePdf())
    }

    @Test
    fun `recursive roots and totals ignore descendants across a batch boundary`() {
        val files = List(300) { WorkspaceFile("$it", "reports/nested/$it", "$it", "text/plain", 5, null, "", "") }
        val sources =
            buildMap<String, WorkspaceMutationSource> {
                for (file in files) put(workspaceFileSelectionKey(file.relativePath), WorkspaceMutationSource.File(file.id))
                for (path in listOf(
                    "reports/nested",
                    "reports",
                    "reports-old",
                )) {
                    put("directory:$path", WorkspaceMutationSource.Directory(path))
                }
            }
        val roots = workspaceSelectionRoots(sources, sources.keys)
        assertEquals(listOf(WorkspaceMutationSource.Directory("reports"), WorkspaceMutationSource.Directory("reports-old")), roots)
        assertEquals(1500L, workspaceResultByteCounts(sources.keys, sources.values.toList(), files, emptyList()).selected)
    }

    @Test
    fun `jobs at one destination keep independent controls under search`() {
        val first = WorkspaceDownload("a", "report.txt", WorkspaceDownloadState.FAILED, 1)
        val second = first.copy(id = "b", state = WorkspaceDownloadState.DOWNLOADING)
        val matches = WorkspaceFileSearchScope(" report ", true).downloads(listOf(first, second))
        val rows = workspaceTransferRows(emptyList(), matches, WorkspaceBrowserSort())
        assertEquals(setOf("download:a", "download:b"), rows.map { it.key }.toSet())
    }

    @Test
    fun `search history restores its scope without filtering a new visit`() {
        val opened = WorkspaceLocationHistory().search("Reports", true).open("Reports")
        assertEquals("", opened.query)
        assertEquals("Reports", opened.back().query)
        assertTrue(opened.back().recursive)
        assertFalse(opened.back().forward().recursive)
    }

    @Test
    fun `metadata filters intersect extension byte bounds and filesystem modification date`() {
        val date = LocalDate.of(2026, 12, 1)
        val midnight = date.atStartOfDay(ZoneId.systemDefault()).toInstant()
        val first = WorkspaceFile("a", "daily/a.TXT", "a.TXT", "text/plain", 5, null, "now", "metadata-time", midnight.toString())
        val last = first.copy(id = "b", sizeBytes = 10)
        val files =
            listOf(
                first,
                first.copy(id = "small", sizeBytes = 4),
                last,
                first.copy(id = "large", sizeBytes = 11),
                first.copy(id = "old", modifiedAt = midnight.minusNanos(1).toString()),
                first.copy(id = "unknown", modifiedAt = null),
                first.copy(id = "pdf", relativePath = "daily/a.pdf"),
            )

        assertEquals(listOf(first, last), WorkspaceMetadataFilters("txt", 5, 10, date).applyTo(files))
        assertEquals(
            listOf(first, files[1], last, files[3], files[4], files[5]),
            WorkspaceMetadataFilters(extension = "txt").applyTo(files),
        )
        assertEquals(files, WorkspaceMetadataFilters().applyTo(files))
    }

    @Test
    fun `modification date range includes both local date boundaries`() {
        val zone = ZoneId.systemDefault()
        val from = LocalDate.of(2026, 12, 1)
        val through = LocalDate.of(2026, 12, 3)
        val firstInstant = from.atStartOfDay(zone).toInstant()
        val throughInstant = through.atTime(23, 59, 59).atZone(zone).toInstant()
        val first = WorkspaceFile("first", "first.txt", "first.txt", "text/plain", 1, null, "now", "metadata", firstInstant.toString())
        val last = first.copy(id = "last", modifiedAt = throughInstant.toString())
        val files =
            listOf(
                first.copy(id = "before", modifiedAt = firstInstant.minusNanos(1).toString()),
                first,
                last,
                first.copy(
                    id = "after",
                    modifiedAt =
                        through
                            .plusDays(1)
                            .atStartOfDay(zone)
                            .toInstant()
                            .toString(),
                ),
                first.copy(id = "unknown", modifiedAt = null),
            )

        assertEquals(
            listOf(first, last),
            WorkspaceMetadataFilters(modifiedSince = from, modifiedThrough = through).applyTo(files),
        )
        assertEquals(
            listOf(files[0], first, last),
            WorkspaceMetadataFilters(modifiedThrough = through).applyTo(files),
        )
    }

    @Test
    fun `folder search follows the chosen search scope`() {
        val local = WorkspaceDirectoryEntry("Reports", "current/Reports")
        val listing = WorkspaceBrowserListing(listOf(local), emptyList())
        val known = listOf("archive/Reports", "current/Reports", "unrelated")

        assertEquals(listOf(local), listing.matchingDirectories("reports", false, known).directories)
        assertEquals(
            listOf("archive/Reports", "current/Reports"),
            listing.matchingDirectories("reports", true, known).directories.map { it.relativePath },
        )
    }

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
                WorkspaceFile(
                    "a",
                    "file10.txt",
                    "file10.txt",
                    "text/plain",
                    5,
                    "sha",
                    "now",
                    "metadata-a",
                    "2026-03-01T10:00:00Z",
                ),
                WorkspaceFile(
                    "b",
                    "file2.txt",
                    "file2.txt",
                    "text/plain",
                    5,
                    "sha",
                    "now",
                    "metadata-b",
                    "2026-12-01T10:00:00Z",
                ),
                WorkspaceFile(
                    "c",
                    "a.pdf",
                    "a.pdf",
                    "application/pdf",
                    20,
                    "sha",
                    "now",
                    "metadata-c",
                    "2026-04-01T10:00:00Z",
                ),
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
