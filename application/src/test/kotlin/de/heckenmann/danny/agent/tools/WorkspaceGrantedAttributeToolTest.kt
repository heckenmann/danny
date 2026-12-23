/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.DirectoryToolPort
import de.heckenmann.danny.agent.tools.api.ToolDirectoryAttributes
import de.heckenmann.danny.agent.tools.api.ToolResult
import de.heckenmann.danny.protocol.ClientDirectoryCapabilityRegistration
import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
import de.heckenmann.danny.workspace.ClientDirectoryCapabilityRegistry
import de.heckenmann.danny.workspace.DannyProtectedDirectoryPolicy
import de.heckenmann.danny.workspace.DirectoryGrantService
import de.heckenmann.danny.workspace.LocalClientDirectoryFileAccess
import de.heckenmann.danny.workspace.UnifiedFileService
import de.heckenmann.danny.workspace.WorkspaceMimeTypeDetector
import de.heckenmann.danny.workspace.seedLegacyServerGrant
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SecureDirectoryStream
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Runs the real workspace:file entry point through persisted server and client grants. */
class WorkspaceGrantedAttributeToolTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun `attributes use real grant mode and revocation without changing normal listing`() {
        val dbPath = temp.resolve("profile/database").toString()
        val project = Files.createDirectory(temp.resolve("grant")).toRealPath()
        val file = Files.writeString(project.resolve("notes.txt"), "hello")
        KnowledgeDbTestFactory.create(dbPath).use { db ->
            val policy = DannyProtectedDirectoryPolicy(dbPath)
            val registry = ClientDirectoryCapabilityRegistry { "desktop-a" }
            val grants = DirectoryGrantService(db.directoryGrantStore, registry, policy)
            val grant = db.directoryGrantStore.seedLegacyServerGrant(project, "Project", DirectoryAccessMode.READ_ONLY)
            val tool = tool(grants)
            val normal = tool.execute("""{"action":"list","rootId":"${grant.id}"}""")
            assertTrue(normal.success)
            assertFalse(normal.content.contains("ownerSupported"))
            val stat = tool.execute("""{"action":"stat","rootId":"${grant.id}","path":"notes.txt"}""")
            assertTrue(stat.success, stat.error)
            assertFalse(stat.content.contains(project.toString()))
            val listing = tool.execute("""{"action":"list","rootId":"${grant.id}","includeAttributes":true}""")
            assertTrue(listing.success, listing.error)
            assertEquals(
                stat.data,
                listing.data!!
                    .jsonObject
                    .getValue("entries")
                    .jsonArray
                    .single(),
            )
            assertCategory(
                "ACCESS_DENIED",
                tool.execute("""{"action":"setPermissions","rootId":"${grant.id}","path":"notes.txt","mode":"0755"}"""),
            )
            assertCategory(
                "ACCESS_DENIED",
                tool.execute("""{"action":"setOwner","rootId":"${grant.id}","path":"notes.txt","owner":"test-user"}"""),
            )
            grants.updateGrant(grant.id, "Project", DirectoryAccessMode.READ_WRITE)
            val supportsSecure = Files.newDirectoryStream(project.root).use { it is SecureDirectoryStream<*> }
            if (supportsSecure && Files.getFileStore(file).supportsFileAttributeView("posix")) {
                val changed = tool.execute("""{"action":"setPermissions","rootId":"${grant.id}","path":"notes.txt","mode":"0755"}""")
                assertTrue(changed.success, changed.error)
                assertEquals(
                    "0755",
                    changed.data!!
                        .jsonObject
                        .getValue("mode")
                        .jsonPrimitive.content,
                )
            }
            assertCategory(
                "INVALID_MODE",
                tool.execute("""{"action":"setPermissions","rootId":"${grant.id}","path":"notes.txt","mode":755}"""),
            )
            assertTrue(grants.removeGrant(grant.id))
            assertCategory("ACCESS_DENIED", tool.execute("""{"action":"stat","rootId":"${grant.id}","path":"notes.txt"}"""))
        }
    }

    @Test
    fun `client owned attribute inspection uses exact retained owner capability`() {
        val dbPath = temp.resolve("profile/database").toString()
        val project = Files.createDirectory(temp.resolve("local")).toRealPath()
        Files.writeString(project.resolve("file.txt"), "local")
        KnowledgeDbTestFactory.create(dbPath).use { db ->
            val policy = DannyProtectedDirectoryPolicy(dbPath)
            val registry = ClientDirectoryCapabilityRegistry { "desktop-a" }
            val grants = DirectoryGrantService(db.directoryGrantStore, registry, policy)
            // A remote capability has no persisted local path and depends on its live owner.
            val registration = ClientDirectoryCapabilityRegistration("grant-live", "desktop-a", "capability-live")
            registry.register(registration, LocalClientDirectoryFileAccess(project, DirectoryAccessMode.READ_WRITE))
            val grant = grants.addClientGrant(registration, "Local", DirectoryAccessMode.READ_WRITE)
            val tool = tool(grants)
            val read = tool.execute("""{"action":"stat","rootId":"${grant.id}","path":"file.txt"}""")
            assertTrue(read.success, read.error)
            assertEquals(
                "file.txt",
                read.data!!
                    .jsonObject
                    .getValue("path")
                    .jsonPrimitive.content,
            )
            grants.updateGrant(grant.id, "Local", DirectoryAccessMode.READ_ONLY)
            assertCategory(
                "ACCESS_DENIED",
                tool.execute("""{"action":"setPermissions","rootId":"${grant.id}","path":"file.txt","mode":"0755"}"""),
            )
            registry.revoke(grant.id)
            assertCategory("CLIENT_DISCONNECTED", tool.execute("""{"action":"stat","rootId":"${grant.id}","path":"file.txt"}"""))
        }
    }

    @Test
    fun `tool failures preserve actionable categories but never expose native paths`() {
        val directory = mockk<DirectoryToolPort>()
        val tool = WorkspaceFileTool(mockk(), directory)
        every { directory.stat("grant", "file.txt") } throws IllegalStateException("ACCESS_DENIED: /private/test.txt")
        assertCategory("ACCESS_DENIED", tool.execute("""{"action":"stat","rootId":"grant","path":"file.txt"}"""))
        every { directory.stat("grant", "file.txt") } throws IllegalStateException("UNSUPPORTED: /private/test.txt")
        val unsupported = tool.execute("""{"action":"stat","rootId":"grant","path":"file.txt"}""")
        assertCategory("UNSUPPORTED", unsupported)
        assertFalse(unsupported.error.orEmpty().contains("/private"))
        every { directory.setOwner("grant", "file.txt", "unknown") } throws IllegalStateException("UNKNOWN_PRINCIPAL: /private/test.txt")
        assertCategory("UNKNOWN_PRINCIPAL", tool.execute("""{"action":"setOwner","rootId":"grant","path":"file.txt","owner":"unknown"}"""))
        assertCategory("INVALID_ROOT", tool.execute("""{"action":"stat","rootId":"workspace","path":"file.txt"}"""))
        assertCategory("INVALID_ROOT", tool.execute("""{"action":"list","includeAttributes":true}"""))
    }

    @Test
    fun `malformed owner capability entries cannot leak absolute paths`() {
        val directories = mockk<DirectoryToolPort>()
        val tool = WorkspaceFileTool(mockk(), directories)
        val invalid =
            ToolDirectoryAttributes(
                path = "/private/test.txt",
                directory = false,
                sizeBytes = 1,
                owner = null,
                group = null,
                mode = null,
                permissions = null,
                ownerSupported = false,
                posixPermissionsSupported = false,
            )
        every { directories.stat("grant", "file.txt") } returns invalid
        val result = tool.execute("""{"action":"stat","rootId":"grant","path":"file.txt"}""")
        assertCategory("MALFORMED_RESULT", result)
        assertFalse(result.error.orEmpty().contains("/private"))
        assertFalse(result.content.contains("/private"))
    }

    private fun tool(grants: DirectoryGrantService): WorkspaceFileTool =
        WorkspaceFileTool(mockk(), DirectoryToolPortAdapter(grants, UnifiedFileService(mockk(), grants), WorkspaceMimeTypeDetector()))

    private fun assertCategory(
        category: String,
        result: ToolResult,
    ) {
        assertFalse(result.success)
        assertEquals(
            category,
            result.data!!
                .jsonObject
                .getValue("category")
                .jsonPrimitive.content,
        )
        assertFalse(result.error.orEmpty().contains(temp.toString()))
    }
}
