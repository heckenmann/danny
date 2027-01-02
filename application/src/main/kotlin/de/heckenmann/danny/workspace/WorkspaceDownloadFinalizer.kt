/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import java.nio.file.Path
import kotlin.io.path.deleteIfExists
import kotlin.io.path.fileSize
import kotlin.io.path.name

/** Validates the completed temporary file and atomically registers its final workspace path. */
internal class WorkspaceDownloadFinalizer(
    private val workspaceFiles: WorkspaceFileService,
    private val detectMimeType: (Path) -> String,
    private val publish: (Path, WorkspaceDownloadTarget) -> Path,
    private val onFinalizing: () -> Unit,
    private val onCompleted: (WorkspaceDownloadJob) -> Unit,
) {
    fun finish(
        temporary: Path,
        target: WorkspaceDownloadTarget,
        job: WorkspaceDownloadJob,
        control: WorkspaceDownloadControl,
    ): WorkspaceFileRecord {
        val size = temporary.fileSize()
        require(size > 0) { "Downloaded file is empty" }
        // Compete with pause under the same lock, but never block resume while waiting.
        do {
            control.awaitReady()
            synchronized(job) { if (!job.paused) job.finalizing = true }
        } while (!job.finalizing)
        onFinalizing()
        val mimeType = detectMimeType(temporary)
        val sha256 = WorkspaceFilePaths.sha256(temporary)
        control.awaitReady()
        job.sizeBytes = size
        job.mimeType = mimeType
        job.sha256 = sha256
        job.validationResult = "validated"
        val destination = publish(temporary, target)
        val registered = register(destination, mimeType, size, sha256, job, control)
        job.mimeType = registered.mimeType
        job.sizeBytes = registered.sizeBytes
        job.sha256 = registered.sha256
        job.validationResult = "accepted"
        job.relativePath = registered.relativePath
        onCompleted(job)
        return registered
    }

    private fun register(
        destination: Path,
        mimeType: String,
        size: Long,
        sha256: String,
        job: WorkspaceDownloadJob,
        control: WorkspaceDownloadControl,
    ): WorkspaceFileRecord =
        runCatching {
            control.awaitReady()
            workspaceFiles.registerDownloadedFile(destination, destination.name, mimeType, size, sha256)
        }.getOrElse { error ->
            job.validationResult = "rejected"
            destination.deleteIfExists()
            throw error
        }
}
