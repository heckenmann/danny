/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime

/** Bounds work on an implicit listing; an explicit sync may continue until all accessible files are checked. */
internal class WorkspaceReconciliationBudget(
    private var entriesRemaining: Int = 32_768,
    private var bytesRemaining: Long = 256L * 1024 * 1024,
) {
    fun visit() {
        if (entriesRemaining-- <= 0) throw WorkspaceReconciliationLimitException()
    }

    fun reserveHash(bytes: Long): Boolean {
        require(bytes >= 0)
        if (bytes > bytesRemaining) return false
        bytesRemaining -= bytes
        return true
    }
}

/** A bounded implicit pass cannot claim a complete snapshot. */
internal class WorkspaceReconciliationLimitException : RuntimeException()

/** Bounded, process-local observations; never a source of authorization or stored file contents. */
internal class WorkspaceObservationCache(
    private val capacity: Int = 32_768,
) {
    private val stamps = LinkedHashMap<String, Stamp>(16, 0.75f, true)

    @Synchronized
    fun matches(
        record: WorkspaceFileRecord,
        attributes: BasicFileAttributes,
        changeTime: FileTime?,
    ): Boolean = changeTime != null && stamps[record.relativePath]?.matches(record, attributes, changeTime) == true

    @Synchronized
    fun remember(
        record: WorkspaceFileRecord,
        attributes: BasicFileAttributes,
        changeTime: FileTime?,
    ) {
        if (changeTime == null || attributes.fileKey() == null) {
            stamps.remove(record.relativePath)
            return
        }
        stamps[record.relativePath] = Stamp(record.id, record.sha256, attributes, changeTime)
        if (stamps.size > capacity) stamps.remove(stamps.keys.first())
    }

    @Synchronized
    fun forget(path: String) {
        stamps.remove(path)
    }

    private class Stamp(
        private val id: String,
        private val hash: String?,
        private val attributes: BasicFileAttributes,
        private val changeTime: FileTime,
    ) {
        fun matches(
            record: WorkspaceFileRecord,
            current: BasicFileAttributes,
            currentChangeTime: FileTime,
        ): Boolean =
            record.id == id &&
                record.sha256 == hash &&
                changeTime == currentChangeTime &&
                record.sizeBytes == attributes.size() &&
                attributes.sameWorkspaceFileVersion(current)
    }
}
