/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.SPARSE
import java.nio.file.StandardOpenOption.WRITE
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BoundedFileRangeTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun `reads from an offset above two gibibytes without advancing the channel cursor`() {
        assumeTrue(Files.getFileStore(temp).supportsFileAttributeView("unix"))
        val offset = Int.MAX_VALUE.toLong() + 8
        FileChannel.open(temp.resolve("sparse"), CREATE_NEW, SPARSE, READ, WRITE).use { channel ->
            val tail = ByteBuffer.wrap(byteArrayOf(21, 22, 23))
            channel.position(offset)
            while (tail.hasRemaining()) channel.write(tail)
            channel.position(1)

            assertContentEquals(byteArrayOf(21, 22, 23), readBoundedFileRange(channel, offset, 8))
            assertEquals(1L, channel.position())
            assertEquals(offset + 3, channel.size())
        }
    }

    @Test
    fun `clamps short reads to the end and returns empty beyond the end`() {
        val path = Files.write(temp.resolve("data"), byteArrayOf(1, 2, 3))
        FileChannel.open(path, READ).use { channel ->
            assertContentEquals(byteArrayOf(2, 3), readBoundedFileRange(channel, 1, 12))
            assertContentEquals(ByteArray(0), readBoundedFileRange(channel, 3, 1))
            assertContentEquals(ByteArray(0), readBoundedFileRange(channel, Long.MAX_VALUE, 1))
        }
    }

    @Test
    fun `rejects negative offsets and invalid chunk sizes before reading`() {
        val path = Files.createFile(temp.resolve("empty"))
        FileChannel.open(path, READ).use { channel ->
            assertFailsWith<IllegalArgumentException> { readBoundedFileRange(channel, -1, 1) }
            assertFailsWith<IllegalArgumentException> { readBoundedFileRange(channel, 0, 0) }
            assertFailsWith<IllegalArgumentException> { readBoundedFileRange(channel, 0, Int.MAX_VALUE) }
        }
    }
}
