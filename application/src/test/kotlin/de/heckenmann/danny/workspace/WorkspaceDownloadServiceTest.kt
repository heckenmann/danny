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
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorkspaceDownloadServiceTest {
    @Test
    fun `invocation progress observes measured bytes before download returns`() {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), tempDir().resolve("db.h2").toString())
        val progress = mutableListOf<Pair<Long, Long?>>()
        var completed = false
        val transfer =
            WorkspaceDownloadTransfer { _, destination, control ->
                control.setTotalBytes(4)
                destination.writeBytes(byteArrayOf(1, 2, 3, 4))
                control.recordProgress(2)
                control.recordProgress(2)
            }
        WorkspaceDownloadService(files, transfer).download(WorkspaceDownloadRequest("https://example.org/file.bin")) { current, total ->
            assertTrue(!completed)
            progress += current to total
        }
        completed = true
        assertEquals(listOf<Pair<Long, Long?>>(0L to 4L, 2L to 4L, 4L to 4L), progress)
        assertTrue(completed)
    }

    @Test
    fun `download uses downloads default and detects content MIME`() {
        val dbPath = tempDir().resolve("data/danny.db").toString()
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, dbPath)
        val transfer = writingTransfer("<!doctype html><title>ok</title>".toByteArray())
        val service = WorkspaceDownloadService(files, transfer)

        val result = service.download(WorkspaceDownloadRequest("https://example.org/report.png"))

        assertEquals("downloads/report.png", result.relativePath)
        assertEquals("text/html", result.mimeType)
        assertEquals(1, store.records.size)
        assertTrue(files.resolveManagedPath(result.relativePath).exists())
    }

    @Test
    fun `download supports nested destination and unique names`() {
        val dbPath = tempDir().resolve("data/danny.db").toString()
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, dbPath)
        val events = mutableListOf<de.heckenmann.danny.protocol.DownloadActivity>()
        val bus = WorkspaceDownloadEventBus()
        bus.addListener(events::add)
        val service = WorkspaceDownloadService(files, writingTransfer(byteArrayOf(1, 2, 3)), eventBus = bus)

        val first = service.download(WorkspaceDownloadRequest("ftp://example.org/archive.bin", "downloads/reports", "summary.bin"))
        val second = service.download(WorkspaceDownloadRequest("ftp://example.org/archive.bin", "downloads/reports", "summary.bin"))

        assertEquals("downloads/reports/summary.bin", first.relativePath)
        assertEquals("downloads/reports/summary-1.bin", second.relativePath)
        assertEquals(second.relativePath, events.last().relativePath)
        assertTrue(files.resolveManagedPath(second.relativePath).readBytes().contentEquals(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun `download publishes started and completed status events`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, tempDir().resolve("db.h2").toString())
        val events = mutableListOf<de.heckenmann.danny.protocol.DownloadActivity>()
        val eventBus = WorkspaceDownloadEventBus()
        eventBus.addListener(events::add)
        val service = WorkspaceDownloadService(files, writingTransfer(byteArrayOf(1, 2, 3)), eventBus = eventBus)

        service.download(WorkspaceDownloadRequest("https://example.org/file.bin"))

        assertEquals(
            listOf(DownloadActivityStatus.STARTED, DownloadActivityStatus.COMPLETED),
            events.map { it.status },
        )
        val completed = events.last()
        assertEquals("application/octet-stream", completed.mimeType)
        assertEquals(3L, completed.sizeBytes)
        assertEquals("accepted", completed.validationResult)
        assertTrue(completed.sha256.orEmpty().isNotBlank())
    }

    @Test
    fun `finalizing state is visible after transfer and before registration`() {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), tempDir().resolve("db.h2").toString())
        val service = WorkspaceDownloadService(files, writingTransfer(byteArrayOf(1, 2, 3)))
        val observed = mutableListOf<WorkspaceDownloadState>()
        service.addListener { observed += service.activeDownloads().singleOrNull()?.state ?: return@addListener }

        service.download(WorkspaceDownloadRequest("https://example.org/file.bin"))

        assertTrue(WorkspaceDownloadState.FINALIZING in observed)
    }

    @Test
    fun `download rejects traversal credentials and unsupported protocols before transfer`() {
        var calls = 0
        val transfer = WorkspaceDownloadTransfer { _, _, _ -> calls++ }
        val service =
            WorkspaceDownloadService(
                WorkspaceFileService(FakeWorkspaceFileStore(), tempDir().resolve("db.h2").toString()),
                transfer,
            )

        assertFailsWith<RuntimeException> { service.download(WorkspaceDownloadRequest("https://example.org/file", "../outside")) }
        assertFailsWith<RuntimeException> { service.download(WorkspaceDownloadRequest("https://user:secret@example.org/file")) }
        assertFailsWith<RuntimeException> { service.download(WorkspaceDownloadRequest("https://example.org/file?api_key=secret")) }
        assertFailsWith<RuntimeException> { service.download(WorkspaceDownloadRequest("https://example.org/file?X-Amz-Signature=secret")) }
        assertFailsWith<RuntimeException> { service.download(WorkspaceDownloadRequest("gopher://example.org/file")) }

        assertEquals(0, calls)
    }

    @Test
    fun `download progress notifications are coalesced`() {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), tempDir().resolve("db.h2").toString())
        val service =
            WorkspaceDownloadService(
                files,
                WorkspaceDownloadTransfer { _, destination, control ->
                    repeat(200) { control.recordProgress(8_192) }
                    destination.writeBytes(byteArrayOf(1))
                },
            )
        var notifications = 0
        service.addListener { notifications++ }

        service.download(WorkspaceDownloadRequest("https://example.org/file.bin"))

        assertTrue(notifications < 10)
    }

    @Test
    fun `failed transfer removes temporary partial file`() {
        val root = tempDir()
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, root.resolve("db/danny.db").toString())
        val transfer =
            WorkspaceDownloadTransfer { _, destination, _ ->
                destination.writeBytes(byteArrayOf(1, 2))
                throw IOException("connection failed")
            }
        val service = WorkspaceDownloadService(files, transfer)

        assertFailsWith<RuntimeException> { service.download(WorkspaceDownloadRequest("sftp://user@example.org/file")) }

        val downloads = files.workspaceRoot().resolve("downloads")
        assertTrue(downloads.exists())
        assertFalse(Files.list(downloads).use { stream -> stream.anyMatch { it.fileName.toString().endsWith(".part") } })
        assertTrue(store.records.isEmpty())
    }

    @Test
    fun `known download size larger than available space is rejected before transfer writes`() {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), tempDir().resolve("db.h2").toString())
        val service =
            WorkspaceDownloadService(
                files,
                WorkspaceDownloadTransfer { _, _, control -> control.setTotalBytes(Long.MAX_VALUE) },
            )

        assertFailsWith<RuntimeException> {
            service.download(WorkspaceDownloadRequest("https://example.org/file.bin"))
        }

        assertTrue(
            service
                .activeDownloads()
                .single()
                .failureMessage
                .orEmpty()
                .contains("Not enough workspace space"),
        )
        assertTrue(files.listFiles().isEmpty())
    }

    @Test
    fun `download can be paused and resumed`() {
        val phases = java.util.concurrent.CopyOnWriteArrayList<DownloadActivityStatus>()
        val root = tempDir()
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, root.resolve("db/danny.db").toString())
        val started = CountDownLatch(1)
        val firstWriteCompleted = CountDownLatch(1)
        val continueTransfer = CountDownLatch(1)
        val downloadCompleted = CountDownLatch(1)
        val downloadFailure = AtomicReference<Throwable?>()
        val transfer =
            WorkspaceDownloadTransfer { _, destination, control ->
                started.countDown()
                control.awaitReady()
                destination.writeBytes(byteArrayOf(1))
                control.recordProgress(1)
                firstWriteCompleted.countDown()
                check(continueTransfer.await(15, TimeUnit.SECONDS))
                control.awaitReady()
                destination.writeBytes(byteArrayOf(2))
                control.recordProgress(1)
            }
        val service = WorkspaceDownloadService(files, transfer)
        thread(start = true) {
            runCatching {
                service.download(WorkspaceDownloadRequest("https://example.org/file.bin"), onProgress = {
                    _,
                    _,
                    ->
                }, onStatus = phases::add)
            }.onFailure(downloadFailure::set)
                .also { downloadCompleted.countDown() }
        }

        assertTrue(started.await(10, TimeUnit.SECONDS), "Timed out waiting for started")
        assertTrue(firstWriteCompleted.await(10, TimeUnit.SECONDS), "Timed out waiting for firstWriteCompleted")
        val id = service.activeDownloads().single().id
        service.pauseDownload(id)
        assertEquals(WorkspaceDownloadState.PAUSED, service.activeDownloads().single().state)
        service.resumeDownload(id)
        assertEquals(WorkspaceDownloadState.DOWNLOADING, service.activeDownloads().single().state)
        continueTransfer.countDown()
        assertTrue(downloadCompleted.await(10, TimeUnit.SECONDS), "Timed out waiting for downloadCompleted")
        downloadFailure.get()?.let { throw it }
        assertTrue(store.records.isNotEmpty())
        assertEquals(
            listOf(
                DownloadActivityStatus.STARTED,
                DownloadActivityStatus.PAUSED,
                DownloadActivityStatus.RESUMED,
                DownloadActivityStatus.COMPLETED,
            ),
            phases.toList(),
        )
    }

    @Test
    fun `cancelling a download removes partial workspace data`() {
        val root = tempDir()
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, root.resolve("db/danny.db").toString())
        val started = CountDownLatch(1)
        val downloadCompleted = CountDownLatch(1)
        val transfer =
            WorkspaceDownloadTransfer { _, destination, control ->
                started.countDown()
                while (!control.isCancelled()) {
                    control.awaitReady()
                    destination.writeBytes(byteArrayOf(1))
                    control.recordProgress(1)
                    Thread.yield()
                }
            }
        val service = WorkspaceDownloadService(files, transfer)
        thread(start = true) {
            runCatching { service.download(WorkspaceDownloadRequest("https://example.org/file.bin")) }
                .also { downloadCompleted.countDown() }
        }

        assertTrue(started.await(10, TimeUnit.SECONDS), "Timed out waiting for started")
        service.cancelDownload(service.activeDownloads().single().id)
        assertTrue(downloadCompleted.await(10, TimeUnit.SECONDS), "Timed out waiting for downloadCompleted")

        assertTrue(service.activeDownloads().isEmpty())
        assertTrue(store.records.isEmpty())
        val downloads = files.workspaceRoot().resolve("downloads")
        assertFalse(Files.list(downloads).use { stream -> stream.anyMatch { it.fileName.toString().endsWith(".part") } })
    }

    private fun writingTransfer(bytes: ByteArray) = WorkspaceDownloadTransfer { _, destination, _ -> destination.writeBytes(bytes) }

    private fun tempDir(): Path = Files.createTempDirectory("danny-download-test")

    private class FakeWorkspaceFileStore : WorkspaceFileStore {
        val records = linkedMapOf<String, WorkspaceFileRecord>()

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
            if (getWorkspaceFileByPath(observed.relativePath)?.id?.let { it != expected?.id } == true) return false
            saveWorkspaceFile(observed)
            return true
        }

        override fun deleteWorkspaceFileIfCurrent(expected: WorkspaceFileRecord): Boolean =
            getWorkspaceFile(expected.id) == expected && deleteWorkspaceFile(expected.id)
    }
}
