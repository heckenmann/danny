/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.workspace.WorkspaceDownloadService
import de.heckenmann.danny.workspace.WorkspaceFileActivity
import de.heckenmann.danny.workspace.WorkspaceFileActivityEventBus
import de.heckenmann.danny.workspace.WorkspaceFileService
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

/** Verifies that server-owned workspace mutations reach the presentation protocol. */
class SpringWorkspaceFilePortTest {
    @Test
    fun `workspace listing exposes the physical file modification time`() {
        val path = Files.createTempFile("workspace-port-mtime", ".txt")
        try {
            val modifiedAt = Instant.parse("2026-12-01T12:30:00Z")
            Files.setLastModifiedTime(path, FileTime.from(modifiedAt))
            val fileService = mockk<WorkspaceFileService>()
            every { fileService.listFiles() } returns
                listOf(
                    WorkspaceFileRecord(
                        id = "file-1",
                        relativePath = "notes.txt",
                        originalName = "notes.txt",
                        mimeType = "text/plain",
                        sizeBytes = 0,
                        sha256 = null,
                        extractedText = null,
                        importedAt = Instant.EPOCH,
                        updatedAt = Instant.EPOCH,
                    ),
                )
            every { fileService.resolveManagedPath("notes.txt") } returns path
            val port = SpringWorkspaceFilePort(fileService, mockk(relaxed = true), WorkspaceFileActivityEventBus(), mockk())

            assertEquals(modifiedAt.toString(), port.listFiles().single().modifiedAt)
        } finally {
            Files.deleteIfExists(path)
        }
    }

    @Test
    fun `server import stores only the selected user submitted payload`() {
        val fileService = mockk<WorkspaceFileService>()
        val bytes = "selected content".toByteArray()
        val record =
            WorkspaceFileRecord(
                id = "file-1",
                relativePath = "imports/notes.txt",
                originalName = "notes.txt",
                mimeType = "text/plain",
                sizeBytes = bytes.size.toLong(),
                sha256 = "hash",
                extractedText = null,
                importedAt = Instant.EPOCH,
                updatedAt = Instant.EPOCH,
            )
        every { fileService.importFile("imports", "notes.txt", bytes) } returns record
        val port = SpringWorkspaceFilePort(fileService, mockk(relaxed = true), WorkspaceFileActivityEventBus(), mockk())
        val imported = port.importFile("imports", "notes.txt", bytes)

        assertEquals("imports/notes.txt", imported.relativePath)
        verify(exactly = 1) { fileService.importFile("imports", "notes.txt", bytes) }
    }

    @Test
    fun `workspace activity listeners receive server mutations`() {
        val activityEvents = WorkspaceFileActivityEventBus()
        val port =
            SpringWorkspaceFilePort(
                mockk<WorkspaceFileService>(relaxed = true),
                mockk<WorkspaceDownloadService>(relaxed = true),
                activityEvents,
                mockk(),
            )
        var notifications = 0
        val registration = port.addListener { notifications++ }

        activityEvents.publish(WorkspaceFileActivity("Workspace file written by JavaScript: report.md."))
        registration.close()
        activityEvents.publish(WorkspaceFileActivity("Workspace file written by JavaScript: ignored.md."))

        assertEquals(1, notifications)
    }
}
