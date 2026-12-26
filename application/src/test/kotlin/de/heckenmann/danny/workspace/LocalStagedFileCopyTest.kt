/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.InterruptedIOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Covers completed local copies and rollback before destination publication. */
class LocalStagedFileCopyTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun `copy publishes complete bytes and their incremental digest`() {
        val content = ByteArray(640 * 1024) { (it % 127).toByte() }
        val source = Files.write(directory.resolve("source.bin"), content)
        val target = directory.resolve("target.bin")

        copyLocalFileStaged({ source }, { target }) { published, size, digest ->
            assertEquals(target, published)
            assertEquals(content.size.toLong(), size)
            assertContentEquals(MessageDigest.getInstance("SHA-256").digest(content), digest)
        }

        assertContentEquals(content, Files.readAllBytes(target))
        assertEquals(setOf(source, target), Files.list(directory).use { it.toList().toSet() })
    }

    @Test
    fun `cancellation before publication preserves source and removes staging`() {
        val source = Files.writeString(directory.resolve("source.txt"), "preserve me")
        val target = directory.resolve("target.txt")
        var resolutions = 0

        try {
            assertFailsWith<InterruptedIOException> {
                copyLocalFileStaged(
                    { source },
                    {
                        if (++resolutions == 2) Thread.currentThread().interrupt()
                        target
                    },
                ) { _, _, _ -> error("A cancelled transfer must not publish") }
            }
            assertTrue(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }

        assertEquals("preserve me", Files.readString(source))
        assertEquals(listOf(source), Files.list(directory).use { it.toList() })
    }

    @Test
    fun `source revision change before publication removes the partial`() {
        val source = Files.writeString(directory.resolve("source.txt"), "source")
        val target = directory.resolve("target.txt")
        var resolutions = 0

        assertFailsWith<FileRangeSourceChanged> {
            copyLocalFileStaged(
                { source },
                {
                    if (++resolutions == 2) Files.writeString(source, "new source contents")
                    target
                },
            ) { _, _, _ -> error("An older source revision must not publish") }
        }

        assertEquals("new source contents", Files.readString(source))
        assertEquals(listOf(source), Files.list(directory).use { it.toList() })
    }

    @Test
    fun `concurrent destination is not replaced`() {
        val source = Files.writeString(directory.resolve("source.txt"), "source")
        val target = directory.resolve("target.txt")
        var resolutions = 0

        assertFailsWith<FileAlreadyExistsException> {
            copyLocalFileStaged(
                { source },
                {
                    if (++resolutions == 2) Files.writeString(target, "keep existing contents")
                    target
                },
            ) { _, _, _ -> error("An existing file must not be overwritten") }
        }

        assertEquals("keep existing contents", Files.readString(target))
        assertEquals(setOf(source, target), Files.list(directory).use { it.toList().toSet() })
    }
}
