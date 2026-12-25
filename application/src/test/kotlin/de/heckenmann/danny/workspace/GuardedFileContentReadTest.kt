/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.ClientDirectoryCapabilityRegistration
import de.heckenmann.danny.protocol.ClientDirectoryFileAccess
import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.protocol.FileContentRead
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.SPARSE
import java.nio.file.StandardOpenOption.WRITE
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Exercises the capability read contract without depending on the desktop transport. */
class GuardedFileContentReadTest {
    @Test
    fun `complete read rejects an oversized snapshot without requesting any bytes`() {
        val oversized =
            object : FileContentRead {
                override val sizeBytes = Long.MAX_VALUE

                override fun readRange(
                    offset: Long,
                    maximumBytes: Int,
                ): ByteArray = error("Oversized content must not be read")

                override fun close() = Unit
            }
        oversized.use { source ->
            assertFailsWith<IllegalArgumentException> { source.readCompleteBytes(8L * 1024 * 1024) }
        }
    }

    @TempDir
    lateinit var root: Path

    @Test
    fun `client reads a sparse offset above two GiB without copying the complete file`() {
        val offset = Int.MAX_VALUE.toLong() + 16
        val path = root.resolve("data.bin")
        FileChannel.open(path, CREATE_NEW, WRITE, SPARSE).use {
            it.write(ByteBuffer.wrap(byteArrayOf(21, 22)), offset)
        }
        val client = LocalClientDirectoryFileAccess(root.toRealPath(), DirectoryAccessMode.READ_ONLY)
        client.openFileRead("data.bin").use {
            assertEquals(offset + 2, it.sizeBytes)
            assertEquals(1024 * 1024, it.readPrefix(1024 * 1024).size)
            assertContentEquals(byteArrayOf(21, 22), it.readRange(offset, 10))
            assertContentEquals(byteArrayOf(), it.readRange(offset + 2, 10))
        }
        assertFailsWith<IllegalArgumentException> { client.openFileRead("../outside.bin") }
    }

    @Test
    fun `does not return bytes after revocation including a change during the read`() {
        var generation = 1
        var closes = 0
        val source =
            guardFileContentRead(
                authorize = { check(generation == 1) },
                open = {
                    object : FileContentRead {
                        override val sizeBytes = 1L

                        override fun readRange(
                            offset: Long,
                            maximumBytes: Int,
                        ): ByteArray {
                            generation++
                            return byteArrayOf(21)
                        }

                        override fun close() {
                            closes++
                        }
                    }
                },
            )
        assertFailsWith<IllegalStateException> { source.readRange(0, 1) }
        assertFailsWith<IllegalStateException> { source.readRange(0, 1) }
        assertEquals(1, closes)
        source.close()
        source.close()
        assertEquals(1, closes)
    }

    @Test
    fun `read ticket cannot cross reconnect and disconnect generations`() {
        val registry = ClientDirectoryCapabilityRegistry { "desktop" }
        val registration = ClientDirectoryCapabilityRegistration("grant", "desktop", "connection")
        Files.write(root.resolve("data.bin"), byteArrayOf(21, 22))
        val real = LocalClientDirectoryFileAccess(root.toRealPath(), DirectoryAccessMode.READ_ONLY)
        var rangeCalls = 0
        var closes = 0
        val access =
            object : ClientDirectoryFileAccess by real {
                override fun openFileRead(relativePath: String): FileContentRead {
                    val source = real.openFileRead(relativePath)
                    return object : FileContentRead by source {
                        override fun readRange(
                            offset: Long,
                            maximumBytes: Int,
                        ): ByteArray {
                            rangeCalls++
                            return source.readRange(offset, maximumBytes)
                        }

                        override fun close() {
                            closes++
                            source.close()
                        }
                    }
                }
            }

        registry.register(registration, access)
        registry.openFileRead("grant", "desktop", "data.bin").use { stale ->
            assertContentEquals(byteArrayOf(21), stale.readRange(0, 1))
            registry.register(registration, access)
            assertFailsWith<IllegalArgumentException> { stale.readRange(1, 1) }
            assertEquals(1, rangeCalls)
            assertEquals(1, closes)
        }
        registry.openFileRead("grant", "desktop", "data.bin").use { fresh ->
            assertContentEquals(byteArrayOf(22), fresh.readRange(1, 1))
            registry.revokeClient("desktop")
            assertFailsWith<IllegalArgumentException> { fresh.readRange(0, 1) }
            assertEquals(2, rangeCalls)
            assertEquals(2, closes)
        }
    }
}
