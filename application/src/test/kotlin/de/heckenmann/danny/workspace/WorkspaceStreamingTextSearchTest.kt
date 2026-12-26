/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.FileContentRead
import de.heckenmann.danny.protocol.MAX_FILE_CONTENT_RANGE_BYTES
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Covers streaming search and the limits of model-visible excerpts. */
class WorkspaceStreamingTextSearchTest {
    @Test
    fun `workspace grep retains line numbers beyond the text preview budget`(
        @TempDir temp: Path,
    ) {
        val workspace = WorkspaceFileService(FakeWorkspaceFileStore(), temp.resolve("db/danny").toString())
        val path = workspace.workspaceRoot().resolve("events.log")
        // Put both matches beyond the old preview and include a non-terminated last line.
        Files.writeString(path, "x".repeat(300_000) + "\r\nTARGET first\r\nother\nTarget final")

        val matches = workspace.grepText("target", "")

        assertEquals(listOf(2, 4), matches.map { it.line })
        assertEquals(listOf("TARGET first", "Target final"), matches.map { it.snippet })
        assertTrue(matches.all { it.path == "events.log" })
    }

    @Test
    fun `finds case insensitive UTF-8 text across byte and decoder boundaries`() {
        val content = ("x".repeat(8190) + " FÄLKEN arrived\r\nfrom the north").encodeToByteArray()
        val source =
            object : FileContentRead {
                override val sizeBytes = content.size.toLong()

                override fun readRange(
                    offset: Long,
                    maximumBytes: Int,
                ): ByteArray = content.copyOfRange(offset.toInt(), minOf(content.size, offset.toInt() + minOf(3, maximumBytes)))

                override fun close() = Unit
            }
        val excerpt = requireNotNull(source.findTextExcerpt("fälken"))
        assertTrue(excerpt.endsWith("FÄLKEN arrived from the north"))
        assertTrue(excerpt.length <= 240)
        assertNull(source.findTextExcerpt("not present"))
    }

    @Test
    fun `searches past 48 MiB without storing the complete file`() {
        val prefix = 48L * 1024 * 1024
        val end = " target after forty-eight MiB".encodeToByteArray()
        var highestRequest = 0L
        val source =
            object : FileContentRead {
                override val sizeBytes = prefix + end.size

                override fun readRange(
                    offset: Long,
                    maximumBytes: Int,
                ): ByteArray {
                    check(maximumBytes <= MAX_FILE_CONTENT_RANGE_BYTES)
                    highestRequest = maxOf(highestRequest, offset)
                    return if (offset >= prefix) {
                        val index = (offset - prefix).toInt()
                        end.copyOfRange(index, minOf(end.size, index + maximumBytes))
                    } else {
                        ByteArray(minOf(maximumBytes.toLong(), prefix - offset).toInt()) { 'a'.code.toByte() }
                    }
                }

                override fun close() = Unit
            }
        assertTrue(requireNotNull(source.findTextExcerpt("target")).endsWith("target after forty-eight MiB"))
        assertEquals(source.sizeBytes, highestRequest)
    }
}
