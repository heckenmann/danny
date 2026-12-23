/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.SPARSE
import java.nio.file.StandardOpenOption.WRITE
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** Exercises safe final publication independently of metadata storage and gRPC. */
class PublishStagedWorkspaceFileTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun `publishes a sparse file larger than an integer without loading its content`() {
        val partial = directory.resolve("transfer.part")
        val destination = directory.resolve("result.dat")
        val offset = Int.MAX_VALUE.toLong() + 16
        FileChannel.open(partial, CREATE_NEW, WRITE, SPARSE).use {
            it.write(ByteBuffer.wrap(byteArrayOf(21)), offset)
        }
        assertEquals(offset + 1, publishStagedWorkspaceFile(partial, destination, Files::size))
        Files.delete(partial)
        assertEquals(offset + 1, Files.size(destination))
    }

    @Test
    fun `does not publish over an existing entry or persist its metadata`() {
        val partial = Files.writeString(directory.resolve("transfer.part"), "new content")
        val destination = Files.writeString(directory.resolve("result.dat"), "existing content")
        assertFailsWith<FileAlreadyExistsException> {
            publishStagedWorkspaceFile(partial, destination) { error("Existing content cannot be persisted as this upload") }
        }
        assertEquals("existing content", Files.readString(destination))
        assertEquals("new content", Files.readString(partial))
    }

    @Test
    fun `rolls back publication if metadata storage fails`() {
        val partial = Files.writeString(directory.resolve("transfer.part"), "new content")
        val destination = directory.resolve("result.dat")
        assertFailsWith<IOException> {
            publishStagedWorkspaceFile(partial, destination) { throw IOException("Metadata store unavailable") }
        }
        assertFalse(Files.exists(destination))
        assertEquals("new content", Files.readString(partial))
    }
}
