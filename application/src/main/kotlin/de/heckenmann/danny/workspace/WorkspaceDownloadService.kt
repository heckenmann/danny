/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.error.WorkspaceFileException
import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.protocol.DownloadActivity
import de.heckenmann.danny.protocol.DownloadActivityStatus
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import mu.KotlinLogging
import org.apache.tika.Tika
import org.springframework.stereotype.Service
import reactor.core.publisher.Flux
import reactor.core.publisher.Sinks
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.io.path.deleteIfExists

/** Coordinates secure remote downloads and registration in the managed workspace. */
@Service
class WorkspaceDownloadService(
    private val workspaceFiles: WorkspaceFileService,
    private val transfer: WorkspaceDownloadTransfer,
    private val mimeDetector: Tika = Tika(),
    private val eventBus: WorkspaceDownloadEventBus = WorkspaceDownloadEventBus(),
) {
    private val requestValidator = WorkspaceDownloadRequestValidator(workspaceFiles::workspaceRoot)
    private val logger = KotlinLogging.logger {}
    private val finalizer =
        WorkspaceDownloadFinalizer(
            workspaceFiles,
            ::detectMimeType,
            ::publish,
            { notifyListeners() },
            { job -> publishStatus(job, DownloadActivityStatus.COMPLETED) },
        )
    private val jobs = ConcurrentHashMap<String, WorkspaceDownloadJob>()
    private val changeSink = Sinks.many().multicast().directBestEffort<Unit>()
    private val emissionLock = Any()
    private val lastProgressNotificationNanos = AtomicLong(0)

    /**
     * Hot stream of active-download refresh hints.
     *
     * Hints are not replayed and may be dropped for slow consumers. Callers must query
     * [activeDownloads] for the authoritative current state.
     */
    val changes: Flux<Unit> = changeSink.asFlux()

    /** Downloads, validates, atomically publishes, and registers one remote file. */
    fun download(
        request: WorkspaceDownloadRequest,
        onProgress: (Long, Long?) -> Unit = { _, _ -> },
    ): WorkspaceFileRecord = download(request, onProgress, {})

    /** Observes the same transfer lifecycle used by Files, without a separate execution or polling loop. */
    fun download(
        request: WorkspaceDownloadRequest,
        onProgress: (Long, Long?) -> Unit,
        onStatus: (DownloadActivityStatus) -> Unit,
    ): WorkspaceFileRecord = performDownload(request, onProgress, onStatus, null)

    private fun performDownload(
        request: WorkspaceDownloadRequest,
        onProgress: (Long, Long?) -> Unit,
        onStatus: (DownloadActivityStatus) -> Unit,
        retryJob: WorkspaceDownloadJob?,
    ): WorkspaceFileRecord {
        var temporary: Path? = null
        val target = requestValidator.normalize(request)
        val id = retryJob?.id ?: UUID.randomUUID().toString()
        val control = newDownloadControl(target.directory, onProgress)
        // Keep the row ID but isolate attempts. A previous finally block must never retire a retry.
        val job = WorkspaceDownloadJob(id, relativePath(target), request, control, onStatus)
        if (retryJob == null) {
            jobs[id] = job
        } else if (!jobs.replace(id, retryJob, job)) {
            throw WorkspaceFileException("Download cancelled", "The download is no longer available.", true)
        }
        publishStatus(job, DownloadActivityStatus.STARTED)
        notifyListeners()
        try {
            val temp = Files.createTempFile(target.directory, ".danny-download-", ".part")
            temporary = temp
            transfer.download(target.source, temp, control)
            return finalizer.finish(temp, target, job, control)
        } catch (error: WorkspaceFileException) {
            if (!control.isCancelled()) markDownloadFailed(job, safeDownloadFailure(error))
            throw error
        } catch (_: WorkspaceDownloadCancelledException) {
            throw WorkspaceFileException("Download cancelled", "The remote download was cancelled before completion.", true)
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            throw WorkspaceFileException("Download cancelled", "The remote download was cancelled before completion.", true)
        } catch (error: Exception) {
            val failure = safeDownloadFailure(error)
            if (!control.isCancelled()) markDownloadFailed(job, failure)
            throw WorkspaceFileException("Download failed", failure, true)
        } finally {
            if (!job.failed) jobs.remove(id, job)
            notifyListeners()
            temporary?.deleteIfExists()
        }
    }

    private fun newDownloadControl(
        directory: Path,
        onProgress: (Long, Long?) -> Unit,
    ): WorkspaceDownloadControl {
        lateinit var control: WorkspaceDownloadControl
        control =
            WorkspaceDownloadControl(
                onProgress = {
                    notifyObserver { onProgress(control.downloadedBytes, control.totalBytes) }
                    notifyProgressListeners()
                },
                onTotal = { total ->
                    requireDownloadSpace(directory, total)
                    notifyObserver { onProgress(control.downloadedBytes, control.totalBytes) }
                    notifyListeners()
                },
            )
        return control
    }

    private fun requireDownloadSpace(
        directory: Path,
        totalBytes: Long,
    ) {
        val available = Files.getFileStore(directory).usableSpace
        if (available > 0 && totalBytes > available) throw IOException("Not enough workspace space for this download")
    }

    private fun markDownloadFailed(
        job: WorkspaceDownloadJob,
        failure: String,
    ) {
        job.failureMessage = failure
        job.finalizing = false
        job.failed = true
        publishStatus(job, DownloadActivityStatus.FAILED, failure)
    }

    /** Returns active and retryable failed downloads. */
    fun activeDownloads(): List<WorkspaceDownload> =
        jobs.values
            .map { job ->
                WorkspaceDownload(
                    id = job.id,
                    relativePath = job.relativePath,
                    state =
                        when {
                            job.failed -> WorkspaceDownloadState.FAILED
                            job.finalizing -> WorkspaceDownloadState.FINALIZING
                            job.paused -> WorkspaceDownloadState.PAUSED
                            else -> WorkspaceDownloadState.DOWNLOADING
                        },
                    downloadedBytes = job.control.downloadedBytes,
                    totalBytes = job.control.totalBytes,
                    failureMessage = job.failureMessage,
                )
            }.sortedBy(WorkspaceDownload::relativePath)

    /** Pauses one active download. */
    fun pauseDownload(id: String) {
        jobs[id]?.let { job ->
            synchronized(job) {
                if (job.paused || job.finalizing || job.failed || job.control.isCancelled()) return
                job.paused = true
                job.control.pause()
            }
            publishStatus(job, DownloadActivityStatus.PAUSED)
            notifyListeners()
        }
    }

    /** Resumes one paused download. */
    fun resumeDownload(id: String) {
        jobs[id]?.let { job ->
            synchronized(job) {
                if (!job.paused || job.failed || job.finalizing || job.control.isCancelled()) return
                job.paused = false
                job.control.resume()
            }
            publishStatus(job, DownloadActivityStatus.RESUMED)
            notifyListeners()
        }
    }

    /** Retries a failed transfer from its original server-held request. */
    fun retryDownload(id: String) {
        val job = jobs[id] ?: return
        synchronized(job) {
            if (!job.failed || job.retrying) return
            job.retrying = true
        }
        try {
            performDownload(job.request, { _, _ -> }, job.onStatus, job)
        } finally {
            synchronized(job) {
                job.retrying = false
            }
        }
    }

    /** Cancels one active download and removes its partial file. */
    fun cancelDownload(id: String) {
        jobs.remove(id)?.let { job ->
            job.control.cancel()
            if (!job.failed) publishStatus(job, DownloadActivityStatus.CANCELLED)
            notifyListeners()
        }
    }

    /** Registers a listener for download progress changes. */
    fun addListener(listener: () -> Unit): AutoCloseable {
        val subscription =
            changes.subscribe(
                {
                    runCatching { listener() }
                        .onFailure { error -> logger.warn(error) { "Workspace download refresh listener failed." } }
                },
                { error -> logger.warn(error) { "Workspace download refresh stream terminated." } },
            )
        return AutoCloseable(subscription::dispose)
    }

    private fun relativePath(target: WorkspaceDownloadTarget): String =
        workspaceFiles
            .workspaceRoot()
            .relativize(target.directory.resolve(target.requestedName))
            .toString()
            .replace('\\', '/')

    private fun notifyListeners() {
        synchronized(emissionLock) {
            val result = changeSink.tryEmitNext(Unit)
            if (result != Sinks.EmitResult.OK) logger.warn { "Unable to emit workspace download refresh: $result" }
        }
    }

    private fun notifyProgressListeners() {
        val now = System.nanoTime()
        val previous = lastProgressNotificationNanos.get()
        if (now - previous < PROGRESS_NOTIFICATION_INTERVAL_NANOS || !lastProgressNotificationNanos.compareAndSet(previous, now)) return
        notifyListeners()
    }

    private fun publishStatus(
        job: WorkspaceDownloadJob,
        status: DownloadActivityStatus,
        detail: String? = null,
    ) {
        eventBus.publish(
            DownloadActivity(
                id = job.id,
                relativePath = job.relativePath,
                status = status,
                downloadedBytes = job.control.downloadedBytes,
                totalBytes = job.control.totalBytes,
                detail = detail,
                mimeType = job.mimeType,
                sizeBytes = job.sizeBytes,
                sha256 = job.sha256,
                validationResult = job.validationResult,
            ),
        )
        notifyObserver { job.onStatus(status) }
    }

    private fun notifyObserver(observer: () -> Unit) {
        runCatching(observer).onFailure { logger.warn { "Workspace download presentation observer failed." } }
    }

    private fun detectMimeType(path: Path): String {
        val bytes = Files.newInputStream(path).use { it.readNBytes(MAX_MIME_DETECTION_BYTES) }
        require(bytes.isNotEmpty()) { "Downloaded file is empty" }
        return mimeDetector.detect(bytes).trim().ifBlank { "application/octet-stream" }
    }

    private fun publish(
        temporary: Path,
        target: WorkspaceDownloadTarget,
    ): Path =
        synchronized(destinationLock) {
            var destination = WorkspaceFilePaths.uniqueDestination(target.directory, target.requestedName)
            try {
                moveAtomically(temporary, destination)
            } catch (_: FileAlreadyExistsException) {
                destination = WorkspaceFilePaths.uniqueDestination(target.directory, target.requestedName)
                moveAtomically(temporary, destination)
            }
            destination
        }

    private fun moveAtomically(
        source: Path,
        destination: Path,
    ) {
        runCatching {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE)
        }.recoverCatching {
            Files.move(source, destination)
        }.fold(onSuccess = {}, onFailure = { throw it })
    }

    private companion object {
        const val MAX_MIME_DETECTION_BYTES = 1024 * 1024
        val destinationLock = Any()
        const val PROGRESS_NOTIFICATION_INTERVAL_NANOS = 100_000_000L
    }
}
