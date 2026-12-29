/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** Exercises the managed move's publication and metadata rollback on a real filesystem. */
class WorkspaceFileTransferOperationsTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `same volume move retains file identity and metadata without a content copy`() {
        val source = Files.writeString(root.resolve("source.txt"), "same file")
        val target = root.resolve("target.txt")
        var saved: WorkspaceFileRecord? = null
        val identity = root.resolve("identity")
        Files.createLink(identity, source)
        val before = record(source)
        val moved =
            operations(before, target) {
                assertEquals(true, Files.isSameFile(identity, target))
                saved = it
            }.move("source.txt", "target.txt")

        assertEquals(moved, saved)
        assertEquals(before.id, moved.id)
        assertEquals(before.sha256, moved.sha256)
        assertEquals(before.extractedText, moved.extractedText)
        assertEquals("same file", Files.readString(target))
        assertFalse(Files.exists(source))
    }

    @Test
    fun `failed metadata save leaves the source in place and rolls back destination`() {
        val source = Files.writeString(root.resolve("source.txt"), "keep source")
        val target = root.resolve("target.txt")
        val unavailable = IOException("Metadata unavailable")
        val failure =
            assertFailsWith<IOException> {
                operations(record(source), target) { throw unavailable }.move("source.txt", "target.txt")
            }
        assertEquals(unavailable, failure)
        assertEquals("keep source", Files.readString(source))
        assertFalse(Files.exists(target))
    }

    @Test
    fun `destination created after path preparation is not replaced`() {
        val source = Files.writeString(root.resolve("source.txt"), "keep source")
        val target = Files.writeString(root.resolve("target.txt"), "keep destination")
        assertFailsWith<FileAlreadyExistsException> {
            operations(record(source), target) { error("Do not persist a colliding move") }.move("source.txt", "target.txt")
        }
        assertEquals("keep source", Files.readString(source))
        assertEquals("keep destination", Files.readString(target))
    }

    @Test
    fun `replacement during persistence survives either publication strategy`() {
        for (local in listOf(true, false)) {
            val source = Files.writeString(root.resolve("source.txt"), "old")
            val target = root.resolve("target-$local.txt")
            val before = record(source)
            var saved: WorkspaceFileRecord? = null
            val moved =
                operations(before, target, local) {
                    Files.writeString(source, "new", java.nio.file.StandardOpenOption.CREATE_NEW)
                    saved = it
                }.move("source.txt", target.fileName.toString())
            assertEquals(moved, saved)
            assertEquals(before.id, moved.id)
            assertEquals("new", Files.readString(source))
            assertEquals("old", Files.readString(target))
        }
    }

    private fun record(source: Path): WorkspaceFileRecord =
        WorkspaceFileRecord(
            id = "stable-file-id",
            relativePath = source.fileName.toString(),
            originalName = source.fileName.toString(),
            mimeType = "text/plain",
            sizeBytes = Files.size(source),
            sha256 = WorkspaceFilePaths.sha256(source),
            extractedText = Files.readString(source),
            importedAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
        )

    private fun operations(
        record: WorkspaceFileRecord,
        target: Path,
        local: Boolean = true,
        persist: (WorkspaceFileRecord) -> Unit,
    ): WorkspaceFileTransferOperations =
        WorkspaceFileTransferOperations(
            { record },
            root::resolve,
            { target },
            persist,
            { root },
            WorkspaceMimeTypeDetector(),
            { _, _ -> local },
        ) { _, _, _, _, _ ->
        }
}
