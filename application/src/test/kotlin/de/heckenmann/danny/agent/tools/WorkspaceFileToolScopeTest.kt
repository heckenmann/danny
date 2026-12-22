/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.workspace.WorkspaceFileService
import io.mockk.mockk
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Covers managed directory scope through the actual workspace tool and file service. */
class WorkspaceFileToolScopeTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun `trailing slash scopes managed list glob grep and search consistently`() {
        val tool = fixture()
        for (action in READ_ACTIONS) {
            val plain = scoped(tool, action, "docs")
            val slash = scoped(tool, action, "docs/")
            assertTrue(plain.success, action)
            assertEquals(plain.content, slash.content, action)
            assertTrue(plain.content.contains("docs/inside.txt"), action)
            assertFalse(plain.content.contains("docs-extra/outside.txt"), action)
            val root = scoped(tool, action, "")
            assertTrue(root.success, action)
            if (action != "list") assertTrue(root.content.contains("docs-extra/outside.txt"), action)
            val empty = scoped(tool, action, "empty/")
            assertTrue(empty.success, action)
            assertFalse(empty.content.contains("inside.txt"), action)
        }
    }

    @Test
    fun `nested directory scope does not include siblings or parent files`() {
        val tool = fixture(includeNested = true)
        for (action in READ_ACTIONS) {
            val plain = scoped(tool, action, "docs/nested")
            val slash = scoped(tool, action, "docs/nested/")
            assertTrue(plain.success, action)
            assertEquals(plain.content, slash.content, action)
            assertTrue(plain.content.contains("docs/nested/deep.txt"), action)
            assertFalse(plain.content.contains("docs/inside.txt"), action)
        }
    }

    @Test
    fun `escaped absolute and ambiguous scopes are rejected before read operations`() {
        val tool = fixture()
        for (action in READ_ACTIONS) {
            for (path in listOf("../docs/", "/docs/", "C:/docs/", "docs//", "docs/../")) {
                assertFalse(scoped(tool, action, path).success, "$action accepted $path")
            }
        }
    }

    @Test
    fun `native path separators in metadata and scope are normalized consistently`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, temp.resolve("data/danny.db").toString())
        val record = files.writeText("docs/nested/deep.txt", "scope needle")
        store.saveWorkspaceFile(record.copy(relativePath = "docs\\nested\\deep.txt"))
        val tool = WorkspaceFileTool(WorkspaceFileToolPortAdapter(files, mockk()))
        for (action in READ_ACTIONS) {
            val plain = scoped(tool, action, "docs/nested")
            val native = scoped(tool, action, "docs\\nested\\")
            assertTrue(native.success, action)
            assertEquals(plain.content, native.content, action)
            assertTrue(native.content.contains("docs/nested/deep.txt"), action)
        }
    }

    private fun fixture(includeNested: Boolean = false): WorkspaceFileTool {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), temp.resolve("data/danny.db").toString())
        files.createManagedFile("docs", "inside.txt", "scope needle".toByteArray(), "text/plain")
        files.createManagedFile("docs-extra", "outside.txt", "scope needle".toByteArray(), "text/plain")
        files.createDirectory("", "empty")
        if (includeNested) {
            files.writeText("docs/nested/deep.txt", "scope needle")
        }
        return WorkspaceFileTool(WorkspaceFileToolPortAdapter(files, mockk()))
    }

    private fun scoped(
        tool: WorkspaceFileTool,
        action: String,
        path: String,
    ) = tool.execute(
        buildJsonObject {
            put("action", action)
            put("rootId", "workspace")
            put("path", path)
            put("query", "needle")
            put("pattern", "**")
        }.toString(),
    )

    private companion object {
        val READ_ACTIONS = listOf("list", "glob", "grep", "search")
    }
}
