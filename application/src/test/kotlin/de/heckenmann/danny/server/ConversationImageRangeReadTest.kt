/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.protocol.FileContentRead
import de.heckenmann.danny.protocol.MAX_FILE_CONTENT_RANGE_BYTES
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

/** Verifies byte-for-byte reconstruction and rejects a snapshot that ends early. */
class ConversationImageRangeReadTest {
    @Test
    fun `assembles the bounded snapshot from two ranges`() {
        val maximum = MAX_FILE_CONTENT_RANGE_BYTES
        val read = mockk<FileContentRead>()
        val first = ByteArray(maximum) { (it % 251).toByte() }
        val tail = byteArrayOf(10, 20, 30)
        every { read.sizeBytes } returns maximum.toLong() + tail.size
        every { read.readRange(0, maximum) } returns first
        every { read.readRange(maximum.toLong(), tail.size) } returns tail

        // Fixed range sizes keep transport buffers bounded while preserving the original bytes.
        assertContentEquals(first + tail, read.readConversationImage())
        verify(exactly = 2) { read.readRange(any(), any()) }
    }

    @Test
    fun `rejects an empty range before the declared end`() {
        val read = mockk<FileContentRead>()
        every { read.sizeBytes } returns 16
        every { read.readRange(0, 16) } returns ByteArray(0)

        // Never hand the image validator an incomplete snapshot.
        assertFailsWith<IllegalArgumentException> { read.readConversationImage() }
    }
}
