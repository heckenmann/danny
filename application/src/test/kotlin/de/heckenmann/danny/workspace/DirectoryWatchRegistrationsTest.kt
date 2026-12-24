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
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.WatchKey
import java.nio.file.WatchService
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DirectoryWatchRegistrationsTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun existingChildrenStopProducingUsableEventsOnRevocation() {
        val root = temp.toRealPath()
        val child = Files.createDirectories(root.resolve("one/two")).toRealPath()
        var authorized = true
        root.fileSystem.newWatchService().use { watch ->
            val registrations = DirectoryWatchRegistrations(root, watch, 8) { authorized }
            assertTrue(registrations.registerTree(root))
            Files.createFile(child.resolve("changed.txt"))
            val key = assertNotNull(awaitCreatedFile(watch, registrations, child, "changed.txt"))
            assertEquals(child, registrations.livePath(key))
            authorized = false
            assertNull(registrations.livePath(key))
            registrations.removeTree(root)
            assertFalse(key.isValid)
        }
    }

    @Test
    fun symbolicLinkIsNeverRegisteredAsSubtree() {
        val root = Files.createDirectory(temp.toRealPath().resolve("granted"))
        val outside = Files.createDirectory(temp.toRealPath().resolve("outside"))
        val link = root.resolve("link")
        assumeTrue(runCatching { Files.createSymbolicLink(link, outside) }.isSuccess)
        root.fileSystem.newWatchService().use { watch ->
            val registrations = DirectoryWatchRegistrations(root, watch, 1) { true }
            assertTrue(registrations.registerTree(root))
            assertFalse(registrations.registerTree(link))
        }
    }

    @Test
    fun newlyDiscoveredSubtreeRespectsRegistrationLimit() {
        val root = temp.toRealPath()
        root.fileSystem.newWatchService().use { watch ->
            val registrations = DirectoryWatchRegistrations(root, watch, 2) { true }
            assertTrue(registrations.registerTree(root))
            val child = Files.createDirectories(root.resolve("one/two"))
            assertFalse(registrations.registerTree(child.parent))
            registrations.removeTree(child.parent)
            assertTrue(registrations.registerTree(child))
        }
    }

    // Native providers may report an ancestor modification before the nested file creation.
    private fun awaitCreatedFile(
        watch: WatchService,
        registrations: DirectoryWatchRegistrations,
        parent: Path,
        name: String,
    ): WatchKey? {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (true) {
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) return null
            val key = watch.poll(remaining, TimeUnit.NANOSECONDS) ?: return null
            val events = key.pollEvents()
            if (registrations.livePath(key) == parent && events.any { it.kind() == ENTRY_CREATE && it.context().toString() == name }) {
                return key
            }
            key.reset()
        }
    }
}
