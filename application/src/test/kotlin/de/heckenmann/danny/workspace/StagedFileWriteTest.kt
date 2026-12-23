/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** Covers incremental uploads and the checks that must pass before publishing the destination. */
class StagedFileWriteTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun `validated chunks are published as one complete file`() {
        val destination = directory.resolve("result.bin")
        val prefix = ByteArray(256 * 1024) { (it % 127).toByte() }
        val suffix = byteArrayOf(21, 22)
        val expected = prefix + suffix
        StagedFileWrite.open(directory, expected.size.toLong()).use { transfer ->
            assertEquals(prefix.size.toLong(), transfer.append(0L, prefix))
            assertEquals(expected.size.toLong(), transfer.append(prefix.size.toLong(), suffix))
            assertFalse(Files.exists(destination))
            val checksum = MessageDigest.getInstance("SHA-256").digest(expected)
            assertEquals(destination, transfer.finish(checksum) { Files.move(it, destination) })
        }
        assertContentEquals(expected, Files.readAllBytes(destination))
        assertEquals(listOf(destination), Files.list(directory).use { it.toList() })
    }

    @Test
    fun `invalid ranges cannot skip overwrite or overrun acknowledged content`() {
        val destination = directory.resolve("result.bin")
        StagedFileWrite.open(directory, 2).use { transfer ->
            assertFailsWith<IllegalArgumentException> { transfer.append(Long.MAX_VALUE, byteArrayOf(1)) }
            assertFailsWith<IllegalArgumentException> { transfer.append(0, ByteArray(256 * 1024 + 1)) }
            assertEquals(1L, transfer.append(0, byteArrayOf(1)))
            assertFailsWith<IllegalArgumentException> { transfer.append(0, byteArrayOf(2)) }
            assertFailsWith<IllegalArgumentException> { transfer.append(1, byteArrayOf(2, 3)) }
            assertEquals(2L, transfer.append(1, byteArrayOf(2)))
            transfer.finish(null) { Files.move(it, destination) }
        }
        assertContentEquals(byteArrayOf(1, 2), Files.readAllBytes(destination))
    }

    @Test
    fun `cancellation truncation digest mismatch and failed publication clean up`() {
        StagedFileWrite.open(directory, 1).use { it.append(0, byteArrayOf(1)) }
        val truncated =
            assertFailsWith<StagedFileWriteException> {
                StagedFileWrite.open(directory, 1).finish(null) { error("Truncated transfer cannot publish") }
            }
        assertEquals(StagedFileWriteFailure.TRANSFER_INTERRUPTED, truncated.reason)
        val mismatch =
            assertFailsWith<StagedFileWriteException> {
                val transfer = StagedFileWrite.open(directory, 1)
                transfer.append(0, byteArrayOf(1))
                transfer.finish(ByteArray(32)) { error("Wrong digest cannot publish") }
            }
        assertEquals(StagedFileWriteFailure.CHECKSUM_MISMATCH, mismatch.reason)
        assertFailsWith<IOException> {
            StagedFileWrite.open(directory, 0).finish(null) { throw IOException("Publication unavailable") }
        }
        assertEquals(0, Files.list(directory).use { it.toList() }.size)
    }

    @Test
    fun `insufficient capacity is rejected without creating a partial file`() {
        val noSpace = assertFailsWith<StagedFileWriteException> { StagedFileWrite.open(directory, Long.MAX_VALUE) }
        assertEquals(StagedFileWriteFailure.INSUFFICIENT_DISK_SPACE, noSpace.reason)
        assertEquals(0, Files.list(directory).use { it.toList() }.size)
    }
}
