/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import jakarta.annotation.PreDestroy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service
import java.io.IOException
import java.nio.file.Path

private const val REAP_INTERVAL_MILLIS = 30_000L

/** Binds managed uploads to the application lifetime and its existing workspace persistence. */
@Service
class ManagedWorkspaceUploadService(
    @Qualifier("serverDataRoot") dataRoot: Path,
    workspace: WorkspaceFileService,
    applicationScope: CoroutineScope,
) {
    internal val uploads = ManagedWorkspaceUploads<WorkspaceFileRecord>(dataRoot, importVerified = workspace::importVerifiedFile)
    private val logger = LoggerFactory.getLogger(ManagedWorkspaceUploadService::class.java)
    private val reaper =
        applicationScope.launch(Dispatchers.IO) {
            try {
                WorkspaceStagingLease.recoverAbandoned(dataRoot) { logger.warn("Could not clean up an abandoned workspace transfer.") }
            } catch (_: IOException) {
                logger.warn("Could not scan for abandoned workspace transfers.")
            }
            while (isActive) {
                delay(REAP_INTERVAL_MILLIS)
                try {
                    uploads.reapExpired()
                } catch (_: IOException) {
                    logger.warn("Could not clean up expired workspace uploads; will retry.")
                }
            }
        }

    /** Stops periodic cleanup and discards incomplete uploads on server shutdown. */
    @PreDestroy
    fun stop() {
        reaper.cancel()
        uploads.close()
    }
}
