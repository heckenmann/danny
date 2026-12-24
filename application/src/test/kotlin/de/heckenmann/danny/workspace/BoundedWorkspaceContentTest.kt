/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.SPARSE
import java.nio.file.StandardOpenOption.WRITE
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Confirms preview limits are applied before materializing the selected content. */
class BoundedWorkspaceContentTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `text preview reads a UTF-8 prefix without loading a sparse large file`() {
        val path = root.resolve("huge.txt")
        FileChannel.open(path, CREATE_NEW, WRITE, SPARSE).use {
            it.write(ByteBuffer.wrap("äbcDEF".encodeToByteArray()))
            it.write(ByteBuffer.wrap(byteArrayOf(21)), Int.MAX_VALUE.toLong() + 16)
        }
        assertEquals("äbc", readWorkspaceTextPrefix(path, 3))
        assertFailsWith<IllegalArgumentException> { readWorkspacePreviewBytes(path, 32) }
    }

    @Test
    fun `small previews respect exact length and handle an empty file`() {
        val path = Files.writeString(root.resolve("sample.txt"), "ä")
        assertEquals("ä", readWorkspaceTextPrefix(path, 10))
        assertContentEquals("ä".encodeToByteArray(), readWorkspacePreviewBytes(path, 2))
        assertFailsWith<IllegalArgumentException> { readWorkspacePreviewBytes(path, 1) }
        assertContentEquals(byteArrayOf(), readWorkspacePreviewBytes(Files.createFile(root.resolve("empty")), 1))
    }
}
