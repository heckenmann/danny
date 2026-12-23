/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.WorkspaceFileRead
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CancellationException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** Exercises transactional publication and cleanup of staged desktop exports. */
class StagedWorkspaceExportTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun `export streams bounded ranges and publishes after close`() {
        val content = ByteArray(700_000) { (it % 127).toByte() }
        val destination = directory.resolve("result.bin")
        val requests = mutableListOf<Long>()
        val progress = mutableListOf<Long>()
        var closed = false

        stagedWorkspaceExport(
            destination,
            { WorkspaceFileRead("ticket", content.size.toLong()) },
            { session, offset, maximum ->
                assertFalse(Files.exists(destination))
                assertEquals("ticket", session)
                check(maximum in 1..262_144)
                requests += offset
                content.copyOfRange(offset.toInt(), minOf(content.size, offset.toInt() + maximum))
            },
            {
                assertFalse(Files.exists(destination))
                closed = true
            },
            {},
            { written, _ -> progress += written },
        )

        assertEquals(true, closed)
        assertEquals(listOf(0L, 262_144L, 524_288L, 700_000L), requests)
        assertEquals(listOf(0L, 700_000L), progress)
        assertContentEquals(content, Files.readAllBytes(destination))
        assertOnly(destination)
    }

    @Test
    fun `concurrent destination creation is not overwritten`() {
        val destination = directory.resolve("result.bin")
        assertFailsWith<FileAlreadyExistsException> {
            stagedWorkspaceExport(
                destination,
                { WorkspaceFileRead("ticket", 1) },
                { _, offset, _ -> if (offset == 0L) byteArrayOf(21) else byteArrayOf() },
                { Files.writeString(destination, "other file") },
                {},
                { _, _ -> },
            )
        }
        assertEquals("other file", Files.readString(destination))
        assertOnly(destination)
    }

    @Test
    fun `cancelled and truncated exports clean up the partial and close the session`() {
        val destination = directory.resolve("result.bin")
        var closed = 0
        var fetched = false
        assertFailsWith<CancellationException> {
            stagedWorkspaceExport(
                destination,
                { WorkspaceFileRead("ticket", 2) },
                { _, _, _ ->
                    fetched = true
                    byteArrayOf(1)
                },
                { closed++ },
                { if (fetched) throw CancellationException() },
                { _, _ -> },
            )
        }
        assertOnly()
        assertFailsWith<IOException> {
            stagedWorkspaceExport(
                destination,
                { WorkspaceFileRead("ticket", 2) },
                { _, _, _ -> byteArrayOf() },
                { closed++ },
                {},
                { _, _ -> },
            )
        }
        assertOnly()
        assertEquals(2, closed)
    }

    @Test
    fun `destination without hard links is reported separately and leaves no output`() {
        FileSystems.newFileSystem(directory.resolve("destination.zip"), mapOf("create" to "true")).use { volume ->
            val destination = volume.getPath("/result.bin")
            assertFailsWith<WorkspaceExportPublicationException> {
                stagedWorkspaceExport(
                    destination,
                    { WorkspaceFileRead("ticket", 1) },
                    { _, offset, _ -> if (offset == 0L) byteArrayOf(21) else byteArrayOf() },
                    {},
                    {},
                    { _, _ -> },
                )
            }
            assertFalse(Files.exists(destination))
            assertEquals(0L, Files.list(volume.getPath("/")).use { it.count() })
        }
    }

    private fun assertOnly(vararg files: Path) {
        assertEquals(files.toList(), Files.list(directory).use { it.toList() })
    }
}
