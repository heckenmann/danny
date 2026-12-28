/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.knowledge.WorkspaceFileStore
import de.heckenmann.danny.protocol.DownloadActivityStatus
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import java.io.IOException
import java.nio.file.Files
import kotlin.io.path.writeBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class WorkspaceDownloadRetryTest {
    @Test
    fun `failed download remains visible and can be retried`() {
        val store = RetryWorkspaceFileStore()
        val files = WorkspaceFileService(store, Files.createTempDirectory("danny-download-retry").resolve("db.h2").toString())
        var attempts = 0
        val events = mutableListOf<DownloadActivityStatus>()
        val transfer =
            WorkspaceDownloadTransfer { _, destination, _ ->
                attempts++
                if (attempts == 1) {
                    destination.writeBytes(byteArrayOf(1, 2))
                    throw IOException("connection failed")
                }
                destination.writeBytes(byteArrayOf(1, 2, 3, 4))
            }
        val service = WorkspaceDownloadService(files, transfer)

        assertFailsWith<RuntimeException> {
            service.download(WorkspaceDownloadRequest("https://example.org/file.bin"), onProgress = { _, _ -> }) { events += it }
        }
        val failed = service.activeDownloads().single()
        assertEquals(WorkspaceDownloadState.FAILED, failed.state)
        assertEquals("connection failed", failed.failureMessage)

        service.retryDownload(failed.id)

        assertTrue(service.activeDownloads().isEmpty())
        assertEquals(
            listOf(
                DownloadActivityStatus.STARTED,
                DownloadActivityStatus.FAILED,
                DownloadActivityStatus.STARTED,
                DownloadActivityStatus.COMPLETED,
            ),
            events,
        )
        assertEquals(2, attempts)
        assertEquals("downloads/file.bin", files.listFiles().single().relativePath)
    }

    private class RetryWorkspaceFileStore : WorkspaceFileStore {
        private val records = linkedMapOf<String, WorkspaceFileRecord>()

        override fun saveWorkspaceFile(record: WorkspaceFileRecord) {
            records[record.id] = record
        }

        override fun listWorkspaceFiles(): List<WorkspaceFileRecord> = records.values.toList()

        override fun getWorkspaceFile(id: String): WorkspaceFileRecord? = records[id]

        override fun getWorkspaceFileByPath(relativePath: String): WorkspaceFileRecord? =
            records.values.firstOrNull { it.relativePath == relativePath }

        override fun deleteWorkspaceFile(id: String): Boolean = records.remove(id) != null

        override fun reconcileWorkspaceFile(
            expected: WorkspaceFileRecord?,
            observed: WorkspaceFileRecord,
        ): Boolean {
            if (expected != null && getWorkspaceFile(expected.id) != expected) return false
            saveWorkspaceFile(observed)
            return true
        }

        override fun deleteWorkspaceFileIfCurrent(expected: WorkspaceFileRecord): Boolean =
            getWorkspaceFile(expected.id) == expected && deleteWorkspaceFile(expected.id)
    }
}
