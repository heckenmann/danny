/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Confirms the directory is bounded before any ZIP members are opened. */
class OdsZipEnvelopeTest {
    @Test
    fun `counts entries in a ZIP with a comment`() {
        assertEquals(3, OdsZipEnvelope.entryCount(zip(entries = 3, comment = "spreadsheet fixture")))
    }

    @Test
    fun `rejects a spreadsheet archive exceeding the entry budget`() {
        assertFailsWith<IllegalArgumentException> { OdsZipEnvelope.entryCount(zip(entries = 513)) }
    }

    @Test
    fun `rejects an incomplete archive`() {
        val complete = zip(entries = 2)
        assertFailsWith<IllegalArgumentException> { OdsZipEnvelope.entryCount(complete.copyOf(complete.size - 1)) }
    }

    @Test
    fun `rejects oversized input before inspecting the directory`() {
        assertFailsWith<IllegalArgumentException> {
            OdsZipEnvelope.entryCount(ByteArray(OdsZipEnvelope.MAX_ARCHIVE_BYTES + 1))
        }
    }

    private fun zip(
        entries: Int,
        comment: String = "",
    ): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { output ->
            output.setComment(comment)
            repeat(entries) {
                output.putNextEntry(ZipEntry("fixture-$it"))
                output.write(byteArrayOf(1))
                output.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
}
