/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.WorkspaceTextEditorFormat
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Exercises editor snapshot behavior through the disk-backed workspace reader. */
class WorkspaceEditorReadTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun `opening a bounded preview does not upgrade metadata by hashing the entire file`() {
        val store = FakeWorkspaceFileStore()
        val service = WorkspaceFileService(store, directory)
        val file = service.importFile("", "note.txt", "start".encodeToByteArray())
        val path = service.resolveManagedPath(file.relativePath)
        java.nio.file.Files
            .writeString(path, "longer than preview")
        val limited = service.requireFileWithoutContent(file.id, null)
        assertNull(limited.sha256)
        val preview = service.readForEditor(file.id, maximumBytes = 6)
        assertEquals("longer", preview.text)
        assertNull(preview.revision)
        assertNull(store.getWorkspaceFile(file.id)?.sha256)
    }

    @Test
    fun `a complete UTF-8 snapshot has an exact revision`() {
        val service = WorkspaceFileService(FakeWorkspaceFileStore(), directory.resolve("danny.db").toString())
        val bytes = "a🙂".encodeToByteArray()
        val file = service.importFile("", "note.md", bytes)
        val snapshot = service.readForEditor(file.id, maximumBytes = 5)
        assertEquals(WorkspaceTextEditorFormat.MARKDOWN, snapshot.format)
        assertEquals("a🙂", snapshot.text)
        assertEquals(textContentDigest(bytes), snapshot.revision)
    }

    @Test
    fun `a large UTF-8 preview has no write revision`() {
        val service = WorkspaceFileService(FakeWorkspaceFileStore(), directory.resolve("danny.db").toString())
        val file = service.importFile("", "note.txt", "a🙂".encodeToByteArray())
        val snapshot = service.readForEditor(file.id, maximumBytes = 3)
        assertEquals("a", snapshot.text)
        assertNull(snapshot.revision)
    }

    @Test
    fun `binary data with a text filename does not open`() {
        val service = WorkspaceFileService(FakeWorkspaceFileStore(), directory.resolve("danny.db").toString())
        val file = service.importFile("", "note.txt", byteArrayOf(0))
        assertFailsWith<IllegalArgumentException> { service.readForEditor(file.id, maximumBytes = 5) }
    }
}
