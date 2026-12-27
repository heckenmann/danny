/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.ClientDirectoryCapabilityRegistration
import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.protocol.TextFileWriteIntent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/** Verifies revision checks at each authorized directory owner. */
class DirectoryGrantTextWriteTest {
    @TempDir
    lateinit var temp: Path

    private lateinit var capabilities: ClientDirectoryCapabilityRegistry
    private lateinit var service: DirectoryGrantService
    private lateinit var store: MemoryDirectoryGrantStore

    @BeforeEach
    fun setUp() {
        capabilities = ClientDirectoryCapabilityRegistry()
        store = MemoryDirectoryGrantStore()
        service =
            DirectoryGrantService(
                store,
                capabilities,
                DannyProtectedDirectoryPolicy(temp.resolve("protected/database").toString()),
            )
    }

    @Test
    fun `conditional server writes reject stale revisions and respect read-only mode`() {
        val grant = store.seedLegacyServerGrant(temp, "Project", DirectoryAccessMode.READ_WRITE)
        val create = TextFileWriteIntent.CreateOnly
        val replace = TextFileWriteIntent.Replace(textContentDigest("original".encodeToByteArray()))
        assertEquals("note.txt", service.publishText(grant.id, "note.txt", "original", create))
        assertThrows(IllegalArgumentException::class.java) {
            service.publishText(grant.id, "note.txt", "duplicate", create)
        }
        assertEquals("note.txt", service.publishText(grant.id, "note.txt", "newest", replace))
        val conflict =
            assertThrows(IllegalArgumentException::class.java) {
                service.publishText(grant.id, "note.txt", "old editor", replace)
            }
        assertTrue(conflict.message.orEmpty().startsWith("WRITE_CONFLICT:"))
        service.updateGrant(grant.id, "Project", DirectoryAccessMode.READ_ONLY)
        assertThrows(IllegalArgumentException::class.java) {
            service.publishText(grant.id, "another.txt", "not authorized", create)
        }
        assertEquals("newest", Files.readString(temp.resolve("note.txt")))
        assertFalse(Files.exists(temp.resolve("another.txt")))
    }

    @Test
    fun `client owner checks replacement and revoked grants cannot write`() {
        val registration = ClientDirectoryCapabilityRegistration("grant-client", "desktop-a", "capability-a")
        capabilities.register(registration, LocalClientDirectoryFileAccess(temp.toRealPath(), DirectoryAccessMode.READ_WRITE))
        val grant = service.addClientGrant(registration, "Local documents", DirectoryAccessMode.READ_WRITE)
        assertEquals("note.txt", service.publishText(grant.id, "note.txt", "before", TextFileWriteIntent.CreateOnly))
        assertEquals("note.txt", service.editText(grant.id, "note.txt", "before", "after"))
        val stale = TextFileWriteIntent.Replace(textContentDigest("before".encodeToByteArray()))
        assertThrows(IllegalArgumentException::class.java) { service.publishText(grant.id, "note.txt", "stale", stale) }
        assertTrue(service.removeGrant(grant.id))
        assertThrows(IllegalArgumentException::class.java) {
            service.publishText(grant.id, "new.txt", "revoked", TextFileWriteIntent.CreateOnly)
        }
        assertEquals("after", Files.readString(temp.resolve("note.txt")))
        assertFalse(Files.exists(temp.resolve("new.txt")))
    }

    @Test
    fun `owner without conditional writes never falls back to overwrite`() {
        val registration = ClientDirectoryCapabilityRegistration("grant-client", "desktop-a", "capability-a")
        val owner = FakeClientDirectoryAccess()
        capabilities.register(registration, owner)
        val grant = service.addClientGrant(registration, "Local documents", DirectoryAccessMode.READ_WRITE)
        assertThrows(UnsupportedOperationException::class.java) {
            service.publishText(grant.id, "note.txt", "new", TextFileWriteIntent.CreateOnly)
        }
        assertFalse(owner.writeCalled)
    }
}
