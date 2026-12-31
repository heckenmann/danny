/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.knowledge.WorkspaceFileStore
import de.heckenmann.danny.protocol.DownloadActivity
import de.heckenmann.danny.protocol.DownloadActivityStatus
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.writeBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class WorkspaceDownloadRetryTest {
    @Test
    fun `a late pause cannot strand a finalizing transfer`(
        @TempDir root: Path,
    ) {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), root)
        val service = WorkspaceDownloadService(files, WorkspaceDownloadTransfer { _, path, _ -> path.writeBytes(byteArrayOf(1)) })
        val finalizing = CountDownLatch(1)
        val statuses = CopyOnWriteArrayList<DownloadActivityStatus>()
        // Deliver a delayed click exactly after the state changes but before registration.
        service.addListener {
            val current = service.activeDownloads().singleOrNull() ?: return@addListener
            if (current.state == WorkspaceDownloadState.FINALIZING && finalizing.count > 0) {
                finalizing.countDown()
                service.pauseDownload(current.id)
                service.resumeDownload(current.id)
            }
        }
        val executor = Executors.newSingleThreadExecutor()
        try {
            val finished =
                executor.submit {
                    service.download(WorkspaceDownloadRequest("https://example.org/report.bin"), { _, _ -> }) { statuses += it }
                }
            assertTrue(finalizing.await(10, TimeUnit.SECONDS))
            finished.get(5, TimeUnit.SECONDS)
            assertEquals(listOf(DownloadActivityStatus.STARTED, DownloadActivityStatus.COMPLETED), statuses.toList())
            assertEquals("downloads/report.bin", files.listFiles().single().relativePath)
        } finally {
            service.activeDownloads().forEach { service.cancelDownload(it.id) }
            executor.shutdownNow()
        }
    }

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

    @Test
    fun `failed cleanup cannot remove a running retry beside an equal name download`(
        @TempDir root: Path,
    ) {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), root)
        val original = files.createManagedFile("downloads", "same.bin", byteArrayOf(9), "application/octet-stream")
        val failed = CountDownLatch(1)
        val allowCleanup = CountDownLatch(1)
        val bothRunning = CountDownLatch(2)
        val release = CountDownLatch(1)
        val attempts = AtomicInteger()
        val events = CopyOnWriteArrayList<DownloadActivity>()
        val bus = WorkspaceDownloadEventBus()
        bus.addListener(events::add)
        val transfer =
            WorkspaceDownloadTransfer { _, destination, control ->
                if (attempts.incrementAndGet() == 1) throw IOException("first attempt failed")
                bothRunning.countDown()
                check(release.await(15, TimeUnit.SECONDS))
                control.awaitReady()
                destination.writeBytes(byteArrayOf(1, 2, 3))
            }
        val service = WorkspaceDownloadService(files, transfer, eventBus = bus)
        val request = WorkspaceDownloadRequest("https://example.org/same.bin")
        val executor = Executors.newFixedThreadPool(3)
        try {
            val first =
                executor.submit {
                    assertFailsWith<RuntimeException> {
                        service.download(request, { _, _ -> }) { status ->
                            if (status == DownloadActivityStatus.FAILED) {
                                failed.countDown()
                                check(allowCleanup.await(15, TimeUnit.SECONDS))
                            }
                        }
                    }
                }
            assertTrue(failed.await(10, TimeUnit.SECONDS))
            val id = service.activeDownloads().single().id
            val other = executor.submit { assertFailsWith<RuntimeException> { service.download(request) } }
            val retry = executor.submit { service.retryDownload(id) }
            assertTrue(bothRunning.await(10, TimeUnit.SECONDS))
            val otherId = service.activeDownloads().single { it.id != id }.id
            allowCleanup.countDown()
            first.get(10, TimeUnit.SECONDS)
            service.cancelDownload(otherId)
            assertEquals(listOf(id), service.activeDownloads().map { it.id })
            release.countDown()
            other.get(10, TimeUnit.SECONDS)
            retry.get(10, TimeUnit.SECONDS)
            assertTrue(service.activeDownloads().isEmpty())
            assertRetryEvents(events, id)
            assertEquals(DownloadActivityStatus.CANCELLED, events.last { it.id == otherId }.status)
            assertEquals(listOf(9.toByte()), Files.readAllBytes(files.resolveManagedPath(original.relativePath)).toList())
        } finally {
            allowCleanup.countDown()
            release.countDown()
            executor.shutdownNow()
        }
    }

    private fun assertRetryEvents(
        events: List<DownloadActivity>,
        id: String,
    ) {
        assertEquals(
            "downloads/same-1.bin",
            events.single { it.id == id && it.status == DownloadActivityStatus.COMPLETED }.relativePath,
        )
        assertEquals(
            listOf(
                DownloadActivityStatus.STARTED,
                DownloadActivityStatus.FAILED,
                DownloadActivityStatus.STARTED,
                DownloadActivityStatus.COMPLETED,
            ),
            events.filter { it.id == id }.map { it.status },
        )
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
