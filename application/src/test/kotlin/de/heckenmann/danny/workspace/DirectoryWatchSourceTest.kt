/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.DirectoryChangeEvent
import de.heckenmann.danny.protocol.DirectoryChangeKind
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DirectoryWatchSourceTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun newSubdirectoryEmitsRelativeCreateModifyAndDelete() {
        val root = temp.toRealPath()
        DirectoryWatchSource("grant", root, { true }).use { source ->
            val dir = Files.createDirectory(root.resolve("new"))
            assertTrue(source.awaitChange("new", DirectoryChangeKind.CREATED))
            val created = Files.createFile(dir.resolve("document.txt"))
            assertTrue(source.awaitChange("new/document.txt", DirectoryChangeKind.CREATED))
            Files.writeString(created, "hello")
            assertTrue(source.awaitChange("new/document.txt", DirectoryChangeKind.MODIFIED))
            Files.delete(created)
            assertTrue(source.awaitChange("new/document.txt", DirectoryChangeKind.DELETED))
        }
    }

    @Test
    fun incompleteCoverageProducesResync() {
        val root = temp.toRealPath()
        Files.createDirectory(root.resolve("unwatched"))
        DirectoryWatchSource("grant", root, { true }, registrationLimit = 1).use { source ->
            assertTrue(source.awaitChange(null, DirectoryChangeKind.OVERFLOW))
        }
    }

    @Test
    fun revokedGenerationYieldsNoPendingEvents() {
        val root = temp.toRealPath()
        var authorized = true
        var now = 0L
        DirectoryWatchSource("grant", root, { authorized }, nanoTime = { now }).use { source ->
            Files.createFile(root.resolve("pending.txt"))
            assertTrue(source.poll().isEmpty())
            authorized = false
            now = TimeUnit.SECONDS.toNanos(1)
            assertEquals(emptyList(), source.poll())
        }
    }

    private fun DirectoryWatchSource.awaitChange(
        path: String?,
        kind: DirectoryChangeKind,
    ): Boolean {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
        val expected = DirectoryChangeEvent("grant", path, kind)
        while (System.nanoTime() - deadline < 0) {
            if (expected in poll()) return true
        }
        return false
    }
}
