/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import de.heckenmann.danny.protocol.FileContentRead
import de.heckenmann.danny.protocol.MAX_FILE_CONTENT_RANGE_BYTES
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Covers immutable selection revisions and staging boundary failures without real user files. */
class ManagedPdfAttachmentSnapshotTest {
    @TempDir
    lateinit var staging: Path

    @Test
    fun `copies bounded reads and changes revision for different equal-size contents`() {
        val content = ByteArray(MAX_FILE_CONTENT_RANGE_BYTES + 73) { (it % 239).toByte() }
        val original = ByteRead(content)
        ManagedPdfAttachmentSnapshot.stage(original, staging).use { first ->
            assertTrue(original.closed, "The original read must close before a parser receives the snapshot")
            assertEquals(2, original.requests)
            assertContentEquals(content, Files.readAllBytes(first.workerInput))
            ManagedPdfAttachmentSnapshot.stage(ByteRead(content.copyOf()), staging).use { same ->
                assertEquals(first.revision, same.revision)
            }
            val change = content.copyOf().also { it[4] = 100 }
            ManagedPdfAttachmentSnapshot.stage(ByteRead(change), staging).use { second ->
                assertNotEquals(first.revision, second.revision)
                assertContentEquals(content, Files.readAllBytes(first.workerInput))
            }
        }
        assertEquals(0L, Files.list(staging).use { it.count() })
    }

    @Test
    fun `an attachment selected from an older revision cannot be read from its replacement`() {
        val listedRevision =
            ManagedPdfAttachmentSnapshot.stage(ByteRead(byteArrayOf(1, 2)), staging).use { it.revision }
        ManagedPdfAttachmentSnapshot.stage(ByteRead(byteArrayOf(1, 3)), staging).use { replacement ->
            val failure = assertFailsWith<IOException> { replacement.requireSelection(listedRevision, 0) }
            assertEquals("The PDF changed; list its attachments again", failure.message)
            assertFailsWith<IOException> { replacement.requireSelection(replacement.revision, -1) }
            replacement.requireSelection(replacement.revision, 0)
        }
        assertEquals(0L, Files.list(staging).use { it.count() })
    }

    @Test
    fun `invalid ranges close the source and leave no partial staging`() {
        val source = ByteRead(byteArrayOf(1), reportedSize = 2)
        assertFailsWith<IOException> { ManagedPdfAttachmentSnapshot.stage(source, staging) }
        assertTrue(source.closed)
        assertEquals(0L, Files.list(staging).use { it.count() })
    }

    @Test
    fun `oversize is rejected before reading or creating a snapshot`() {
        val source = ByteRead(byteArrayOf(), reportedSize = 32L * 1024 * 1024 + 1)
        assertFalse(source.closed)
        assertFailsWith<IOException> { ManagedPdfAttachmentSnapshot.stage(source, staging) }
        assertTrue(source.closed)
        assertEquals(0, source.requests)
        assertEquals(0L, Files.list(staging).use { it.count() })
    }

    @Test
    fun `a failing source close still discards the copied PDF`() {
        val source = ByteRead(byteArrayOf(1), failOnClose = true)
        assertFailsWith<IOException> { ManagedPdfAttachmentSnapshot.stage(source, staging) }
        assertTrue(source.closed)
        assertEquals(0L, Files.list(staging).use { it.count() })
    }

    private class ByteRead(
        private val contents: ByteArray,
        reportedSize: Long = contents.size.toLong(),
        private val failOnClose: Boolean = false,
    ) : FileContentRead {
        override val sizeBytes = reportedSize
        var closed = false
            private set
        var requests = 0
            private set

        override fun readRange(
            offset: Long,
            maximumBytes: Int,
        ): ByteArray {
            check(!closed)
            require(maximumBytes in 1..MAX_FILE_CONTENT_RANGE_BYTES)
            requests++
            return contents.copyOfRange(offset.toInt(), minOf(contents.size, offset.toInt() + maximumBytes))
        }

        override fun close() {
            closed = true
            if (failOnClose) throw IOException("Synthetic close failure")
        }
    }
}
