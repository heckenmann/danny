/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.DirectoryGrantRecord
import de.heckenmann.danny.knowledge.DirectoryGrantStore
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ServerDirectoryWatchLifecycleTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun restoresServerGrantsOnlyAndChecksPersistenceBeforeDelivery() {
        val root = Files.createDirectory(temp.resolve("grant")).toRealPath()
        val protected = Files.createDirectory(temp.resolve("protected")).toRealPath()
        val store = MemoryStore()
        store.saveDirectoryGrant(record("server", root, "SERVER"))
        store.saveDirectoryGrant(record("client", root, "CLIENT"))
        val signal = DirectoryWatchSignal()
        val lifecycle = ServerDirectoryWatchLifecycle(store, DannyProtectedDirectoryPolicy(protected, emptySet()), signal)
        try {
            lifecycle.restore()
            assertTrue(signal.await(5_000), "Server watch did not register the test root")
            assertEquals("server", lifecycle.drain("server").single().grantId)
            assertTrue(lifecycle.drain("client").isEmpty())
            store.deleteDirectoryGrant("server")
            assertTrue(lifecycle.drain("server").isEmpty())
            lifecycle.start("server")
            assertTrue(lifecycle.drain("server").isEmpty())
        } finally {
            lifecycle.shutdown()
        }
    }

    private fun record(
        id: String,
        root: Path,
        origin: String,
    ) = DirectoryGrantRecord(id, id, root.toString(), origin, "READ_ONLY", null, Instant.EPOCH, Instant.EPOCH)

    internal class MemoryStore : DirectoryGrantStore {
        private val records = ConcurrentHashMap<String, DirectoryGrantRecord>()

        override fun saveDirectoryGrant(record: DirectoryGrantRecord) {
            records[record.id] = record
        }

        override fun listDirectoryGrants(): List<DirectoryGrantRecord> = records.values.toList()

        override fun getDirectoryGrant(id: String): DirectoryGrantRecord? = records[id]

        override fun getDirectoryGrantByCanonicalRoot(canonicalRoot: String): DirectoryGrantRecord? =
            records.values.firstOrNull { it.canonicalRoot == canonicalRoot }

        override fun deleteDirectoryGrant(id: String): Boolean = records.remove(id) != null

        override fun updateDirectoryGrant(record: DirectoryGrantRecord): Boolean = error("Not used")

        override fun bindClientDirectoryRoot(
            id: String,
            ownerClientId: String,
            canonicalRoot: String,
            updatedAt: Instant,
        ): Boolean = error("Not used")
    }
}
