/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Checks complete, exact-byte text snapshots instead of destructive preview-based editing. */
class EditableTextSnapshotTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `complete text snapshot retains line endings and hashes the original bytes`() {
        val content = "one\r\nZürich\n"
        val file = Files.writeString(root.resolve("note.txt"), content)
        LocalFileRangeSource { file }.openFileRead().use {
            val snapshot = it.readEditableText(1024)
            assertEquals(content, snapshot.text)
            assertEquals(WorkspaceFilePaths.sha256(file), snapshot.sha256)
        }
    }

    @Test
    fun `larger document cannot be silently edited from a prefix`() {
        val file = Files.writeString(root.resolve("note.txt"), "prefix" + "x".repeat(4096))
        LocalFileRangeSource { file }.openFileRead().use {
            val failure = assertFailsWith<IllegalArgumentException> { it.readEditableText(1024) }
            assertTrue(failure.message.orEmpty().startsWith("FILE_TOO_LARGE:"))
        }
        assertEquals(4102L, Files.size(file))
    }

    @Test
    fun `malformed UTF-8 cannot become lossy replacement text`() {
        val bytes = byteArrayOf(0xc3.toByte(), 0x28)
        val file = Files.write(root.resolve("note.txt"), bytes)
        LocalFileRangeSource { file }.openFileRead().use {
            val failure = assertFailsWith<IllegalArgumentException> { it.readEditableText(1024) }
            assertTrue(failure.message.orEmpty().startsWith("INVALID_TEXT:"))
        }
        assertEquals(bytes.toList(), Files.readAllBytes(file).toList())
    }

    @Test
    fun `empty file has a real digest and complete empty content`() {
        val file = Files.createFile(root.resolve("empty.txt"))
        LocalFileRangeSource { file }.openFileRead().use {
            val snapshot = it.readEditableText(1024)
            assertEquals("", snapshot.text)
            assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", snapshot.sha256)
        }
    }
}
