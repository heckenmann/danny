/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.io.Closeable
import java.nio.file.Path

/** Owns per-service private staging outside the visible workspace and delegates bounded writes. */
internal class ManagedWorkspaceUploads<T>(
    private val dataRoot: Path,
    private val sessions: StagedFileWriteSessions<T> = StagedFileWriteSessions(),
    private val importVerified: (directory: String, name: String, partial: Path) -> T,
) : Closeable {
    private var staging: WorkspaceStagingLease? = null
    private var closed = false

    @Synchronized
    fun begin(
        owner: String,
        directory: String,
        name: String,
        size: Long,
    ): String {
        check(!closed) { "Workspace uploads are closed" }
        val privateDirectory =
            (staging ?: WorkspaceStagingLease.create(dataRoot).also { staging = it }).directory
        return sessions.begin(owner, privateDirectory, size) { importVerified(directory, name, it) }
    }

    fun append(
        owner: String,
        id: String,
        offset: Long,
        bytes: ByteArray,
    ): Long = sessions.append(owner, id, offset, bytes)

    fun finish(
        owner: String,
        id: String,
        checksum: ByteArray?,
    ): T = sessions.finish(owner, id, checksum)

    fun abort(
        owner: String,
        id: String,
    ) = sessions.abort(owner, id)

    fun reapExpired() = sessions.reapExpired()

    @Synchronized
    override fun close() {
        closed = true
        sessions.close()
        staging?.close()
        staging = null
    }
}
