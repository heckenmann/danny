/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TableImportUploadsTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `completed upload is decoded once for its owner without creating a workspace file`() {
        val workspace = Files.createDirectory(root.resolve("workspace"))
        val source = TableDocument("Source", listOf(TableColumn("Label")), listOf(listOf("Grüße")))
        val bytes = TableDocumentCodec.encode(source)
        TableImportUploads(root, TableDocumentCodec.MAX_BYTES) { TableImportConversion.native("Preview", it) }.use { uploads ->
            val id = uploads.begin("owner", bytes.size.toLong())
            uploads.append("owner", id, 0, bytes)
            assertFailsWith<IllegalStateException> { uploads.finish("other", id, null) }
            assertEquals(source.copy(name = "Preview"), uploads.finish("owner", id, null))
            assertFailsWith<IllegalStateException> { uploads.finish("owner", id, null) }
            assertEquals(0L, Files.list(workspace).use { it.count() })
        }
        assertEquals(listOf(workspace), Files.list(root).use { it.toList() })
    }

    @Test
    fun `oversize incomplete and aborted inputs never reach the decoder`() {
        TableImportUploads(root, 3) { error("Unverified bytes reached the decoder") }.use { uploads ->
            assertFailsWith<IllegalArgumentException> { uploads.begin("owner", 4) }
            val short = uploads.begin("owner", 3)
            uploads.append("owner", short, 0, byteArrayOf(1))
            assertFailsWith<IOException> { uploads.finish("owner", short, null) }

            val aborted = uploads.begin("owner", 3)
            uploads.abort("owner", aborted)
            assertFailsWith<IllegalStateException> { uploads.finish("owner", aborted, null) }
        }
        assertEquals(0L, Files.list(root).use { it.count() })
    }
}
