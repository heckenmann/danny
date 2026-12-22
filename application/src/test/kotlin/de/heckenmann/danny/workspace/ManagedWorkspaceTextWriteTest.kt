/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.TextFileWriteIntent
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Covers managed and JavaScript conditional text behavior through the filesystem and metadata facade. */
class ManagedWorkspaceTextWriteTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `Windows replacement retains identity of a legacy backslash metadata record`() {
        assumeTrue(File.separatorChar == '\\')
        val store = FakeWorkspaceFileStore()
        val service = WorkspaceFileService(store, root.resolve("data/danny.db").toString())
        val record = service.createText("reports/legacy.txt", "original", 1024)
        store.saveWorkspaceFile(record.copy(relativePath = record.relativePath.replace('/', File.separatorChar)))
        assertEquals(record.id, service.requireFile(null, "reports/legacy.txt").id)
        val intent = TextFileWriteIntent.Replace(textContentDigest("original".encodeToByteArray()))
        val saved = service.replaceTextAtRevision("reports/legacy.txt", "replacement", 1024, intent)
        assertEquals(record.id, saved.id)
        assertEquals("reports/legacy.txt", saved.relativePath)
        assertEquals(listOf(saved), service.listFiles())
    }

    @Test
    fun `managed replace rejects stale revision and never creates missing parents`() =
        withDatabasePath(root.resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
            val record = service.createText("reports/result.txt", "original", 1024)
            assertEquals("reports/result.txt", record.relativePath)
            val revision = TextFileWriteIntent.Replace(textContentDigest("original".encodeToByteArray()))
            val saved = service.replaceTextAtRevision(record.relativePath, "modified", 1024, revision)
            assertEquals(record.id, saved.id)

            val stale =
                assertFailsWith<IllegalArgumentException> {
                    service.replaceTextAtRevision(record.relativePath, "stale write", 1024, revision)
                }
            assertTrue(stale.message.orEmpty().startsWith("WRITE_CONFLICT:"))
            assertEquals("modified", service.resolveManagedPath(record.relativePath).readText())

            val absent =
                assertFailsWith<IllegalArgumentException> {
                    service.replaceTextAtRevision("missing/sub/result.txt", "new", 1024, revision)
                }
            assertTrue(absent.message.orEmpty().startsWith("WRITE_CONFLICT:"))
            assertTrue(service.listDirectories().none { it.startsWith("missing") })
        }

    @Test
    fun `create-only managed text keeps the original file and metadata on conflict`() =
        withDatabasePath(root.resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
            val record = service.createText("reports/result.txt", "original", 1024)

            val failure =
                assertFailsWith<IllegalArgumentException> {
                    service.createText(record.relativePath, "replacement", 1024)
                }

            assertTrue(failure.message.orEmpty().startsWith("WRITE_CONFLICT:"))
            assertEquals("original", service.resolveManagedPath(record.relativePath).readText())
            assertEquals(record.id, service.listFiles().single().id)
        }

    @Test
    fun `editing a text document preserves content past the preview limit`() =
        withDatabasePath(root.resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
            val tail = "x".repeat(120_001) + "\nEnd"
            val record = service.writeText("long.txt", "Start\n" + tail)

            service.replaceText(record.relativePath, "Start", "Changed")

            assertEquals("Changed\n" + tail, service.resolveManagedPath(record.relativePath).readText())
        }

    @Test
    fun `oversized editable text is not truncated or written`() =
        withDatabasePath(root.resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
            val content = "Start\n" + "x".repeat(256 * 1024)
            val record = service.writeText("oversize.txt", content)

            val failure =
                assertFailsWith<IllegalArgumentException> {
                    service.replaceText(record.relativePath, "Start", "Changed")
                }

            assertTrue(failure.message.orEmpty().startsWith("FILE_TOO_LARGE:"))
            assertEquals(content, service.resolveManagedPath(record.relativePath).readText())
        }

    @Test
    fun `javascript creates only and an intentional replacement retains the metadata identity`() =
        withDatabasePath(root.resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
            val writer = WorkspaceJavaScriptWriter(service)

            val first = writer.write("reports/result.md", "old")
            val original = service.listFiles().single()
            val conflict = assertFailsWith<IllegalArgumentException> { writer.write(first.relativePath, "new content") }
            assertTrue(conflict.message.orEmpty().startsWith("WRITE_CONFLICT:"))
            assertEquals("old", service.resolveManagedPath(first.relativePath).readText())

            val current = TextFileWriteIntent.Replace(textContentDigest("old".encodeToByteArray()))
            val saved = service.replaceTextAtRevision(first.relativePath, "new content", 1024, current)
            assertEquals(original.id, saved.id)
            assertEquals(saved, service.listFiles().single())
            assertEquals("new content", service.resolveManagedPath(first.relativePath).readText())
            assertEquals(11L, saved.sizeBytes)
        }

    private fun withDatabasePath(
        path: String,
        block: (String) -> Unit,
    ) {
        block(path)
    }
}
