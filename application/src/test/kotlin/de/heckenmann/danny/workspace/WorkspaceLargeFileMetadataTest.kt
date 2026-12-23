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
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.SPARSE
import java.nio.file.StandardOpenOption.WRITE
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkspaceLargeFileMetadataTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `search reports incomplete content metadata for a newly discovered large file`() {
        val service = WorkspaceFileService(FakeWorkspaceFileStore(), root)
        val file = service.workspaceRoot().resolve("large.bin")
        FileChannel.open(file, CREATE_NEW, WRITE, SPARSE).use { channel ->
            channel.write(ByteBuffer.wrap(byteArrayOf(1)), 256L * 1024 * 1024)
        }
        val result = service.searchFiles("large")
        assertTrue(result.incompleteMetadata)
        assertEquals(
            "large.bin",
            result.matches
                .single()
                .record.relativePath,
        )
        assertNull(
            result.matches
                .single()
                .record.sha256,
        )
        val filtered = service.searchFiles("large", mimeType = "text/plain")
        assertTrue(filtered.incompleteMetadata)
        assertTrue(filtered.matches.isEmpty())
        val unknownType = service.searchFiles("application/octet-stream")
        assertTrue(unknownType.incompleteMetadata)
        assertTrue(unknownType.matches.isEmpty())
    }
}
