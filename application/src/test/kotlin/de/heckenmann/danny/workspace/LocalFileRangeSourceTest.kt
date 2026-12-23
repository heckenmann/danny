/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LocalFileRangeSourceTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun `stat and read use an authorized regular file`() {
        val path = Files.write(temp.resolve("data"), byteArrayOf(1, 2, 3))
        val source = LocalFileRangeSource { path }
        val revision = source.stat()

        assertEquals(3L, revision.size)
        assertContentEquals(byteArrayOf(2, 3), source.read(revision, 1, 2))
    }

    @Test
    fun `a newer version cannot be read with the old revision`() {
        val path = Files.write(temp.resolve("data"), byteArrayOf(1, 2, 3))
        val source = LocalFileRangeSource { path }
        val revision = source.stat()
        Files.write(path, byteArrayOf(4), APPEND)

        assertFailsWith<FileRangeSourceChanged> { source.read(revision, 1, 2) }
    }

    @Test
    fun `same size edits with restored modification time invalidate a range session`() {
        val path = Files.write(temp.resolve("data"), byteArrayOf(1, 2, 3))
        val changeTime = readWorkspaceChangeTime(path)
        assumeTrue(changeTime != null)
        val source = LocalFileRangeSource { path }
        val revision = source.stat()
        val modified = Files.getLastModifiedTime(path)
        Files.write(path, byteArrayOf(4, 5, 6))
        Files.setLastModifiedTime(path, modified)
        assumeTrue(readWorkspaceChangeTime(path) != changeTime)

        assertFailsWith<FileRangeSourceChanged> { source.read(revision, 0, 1) }
    }

    @Test
    fun `changes observed after reading invalidate the result`() {
        val path = Files.write(temp.resolve("data"), byteArrayOf(1, 2, 3))
        var resolutions = 0
        val source =
            LocalFileRangeSource {
                if (++resolutions == 3) Files.write(path, byteArrayOf(4), APPEND)
                path
            }
        val revision = source.stat()

        assertFailsWith<FileRangeSourceChanged> { source.read(revision, 1, 2) }
    }

    @Test
    fun `revocation observed after reading withholds the result`() {
        val path = Files.write(temp.resolve("data"), byteArrayOf(1, 2, 3))
        var resolutions = 0
        val source =
            LocalFileRangeSource {
                check(++resolutions < 3) { "The grant was revoked" }
                path
            }
        val revision = source.stat()

        assertFailsWith<IllegalStateException> { source.read(revision, 1, 2) }
    }
}
