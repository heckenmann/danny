/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.protocol.TextFileWriteIntent
import de.heckenmann.danny.workspace.ClientDirectoryCapabilityRegistry
import de.heckenmann.danny.workspace.DannyProtectedDirectoryPolicy
import de.heckenmann.danny.workspace.textContentDigest
import java.nio.file.Files
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Verifies that desktop-owned directory capabilities keep authorization at the client boundary. */
class LocalClientDirectoryGrantAdministrationPortTest {
    @Test
    fun `client capability contains reads writes and revocation within its selected directory`() {
        val temp = createTempDirectory("danny-client-directory-test")
        val root = Files.createDirectory(temp.resolve("documents"))
        Files.writeString(root.resolve("notes.txt"), "before")
        val registry = ClientDirectoryCapabilityRegistry()
        val port =
            LocalClientDirectoryGrantAdministrationPort(
                registry,
                DannyProtectedDirectoryPolicy(temp.resolve("protected/database").toString()),
                clientId = "desktop-a",
            )

        val registration = port.prepareDirectoryGrant(root.toString(), DirectoryAccessMode.READ_WRITE)
        val access = registry.requireAccess(registration.grantId, registration.clientId)

        assertEquals("before", access.readText("notes.txt"))
        assertFailsWith<IllegalArgumentException> { access.writeText("notes.txt", "unexpected overwrite") }
        val intent = TextFileWriteIntent.Replace(textContentDigest("before".encodeToByteArray()))
        assertEquals("notes.txt", access.publishText("notes.txt", "after", intent))
        assertEquals("after", Files.readString(root.resolve("notes.txt")))
        assertFailsWith<IllegalArgumentException> { access.readText("../outside.txt") }

        registry.revokeClient(registration.clientId)

        assertFalse(registry.isAvailable(registration))
        assertFailsWith<IllegalArgumentException> { registry.requireAccess(registration.grantId, registration.clientId) }
    }

    @Test
    fun `client cannot grant data directory or an ancestor of it`() {
        val temp = createTempDirectory("danny-client-directory-test")
        val data = Files.createDirectory(temp.resolve("data"))
        val documents = Files.createDirectory(temp.resolve("documents"))
        val port =
            LocalClientDirectoryGrantAdministrationPort(
                ClientDirectoryCapabilityRegistry(),
                DannyProtectedDirectoryPolicy(data.resolve("danny.db").toString()),
                clientId = "desktop-a",
            )

        assertFailsWith<IllegalArgumentException> {
            port.prepareDirectoryGrant(data.toString(), DirectoryAccessMode.READ_ONLY)
        }
        assertFailsWith<IllegalArgumentException> {
            port.prepareDirectoryGrant(temp.toString(), DirectoryAccessMode.READ_ONLY)
        }

        val registration = port.prepareDirectoryGrant(documents.toString(), DirectoryAccessMode.READ_ONLY)
        assertTrue(registration.grantId.startsWith("grant-"))
    }
}
