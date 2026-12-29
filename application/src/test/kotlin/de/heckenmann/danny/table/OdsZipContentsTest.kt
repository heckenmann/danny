/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OdsZipContentsTest {
    @Test
    fun `reads normal entries and an empty directory at the exact limits`() {
        val bytes = archive("Pictures/" to "", "content.xml" to "sheet", "styles.xml" to "style")
        assertDoesNotThrow { OdsZipContents.verify(bytes, maxEntryBytes = 5, maxTotalBytes = 10) }
    }

    @Test
    fun `rejects an entry outside the configured size`() {
        val bytes = archive("content.xml" to "sheet")
        assertThrows(IllegalArgumentException::class.java) {
            OdsZipContents.verify(bytes, maxEntryBytes = 4, maxTotalBytes = 10)
        }
    }

    @Test
    fun `bounds the sum of individually accepted entries`() {
        val bytes = archive("content.xml" to "sheet", "styles.xml" to "style")
        assertThrows(IllegalArgumentException::class.java) {
            OdsZipContents.verify(bytes, maxEntryBytes = 5, maxTotalBytes = 9)
        }
    }

    private fun archive(vararg entries: Pair<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
}
