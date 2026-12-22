/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Exercises isolation outside the visible workspace and cleanup on service shutdown. */
class ManagedWorkspaceUploadsTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `verified content is handed to the requested internal import and staging is removed on close`() {
        // The staging lease intentionally resolves aliases such as macOS /var before publication.
        val canonicalRoot = root.toRealPath()
        val workspace = Files.createDirectory(canonicalRoot.resolve("workspace"))
        ManagedWorkspaceUploads(root) { directory, name, partial ->
            assertEquals("imports", directory)
            assertEquals("note.txt", name)
            assertEquals(canonicalRoot, partial.parent.parent)
            assertTrue(!partial.startsWith(workspace))
            Files.readString(partial)
        }.use { uploads ->
            val id = uploads.begin("owner", "imports", "note.txt", 3)
            assertEquals(3L, uploads.append("owner", id, 0, "abc".encodeToByteArray()))
            assertEquals("abc", uploads.finish("owner", id, null))
        }
        assertEquals(listOf(workspace), Files.list(canonicalRoot).use { it.toList() })
    }

    @Test
    fun `close discards unfinished content and prevents subsequent access`() {
        val uploads = ManagedWorkspaceUploads(root) { _, _, _ -> error("Unfinished upload cannot publish") }
        val id = uploads.begin("owner", "", "unfinished.txt", 100)
        uploads.append("owner", id, 0, byteArrayOf(21))
        uploads.close()
        uploads.close()
        assertFailsWith<IllegalStateException> { uploads.begin("owner", "", "more.txt", 1) }
        assertFailsWith<IllegalStateException> { uploads.finish("owner", id, null) }
        assertEquals(0L, Files.list(root).use { it.count() })
    }
}
