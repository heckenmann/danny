/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import java.nio.file.attribute.BasicFileAttributes

/** Bounds work on an implicit listing; an explicit sync may continue until all accessible files are checked. */
internal class WorkspaceReconciliationBudget(
    private var entriesRemaining: Int = 32_768,
    private var bytesRemaining: Long = 256L * 1024 * 1024,
) {
    fun visit() {
        if (entriesRemaining-- <= 0) throw WorkspaceReconciliationLimitException()
    }

    fun hash(bytes: Long) {
        if (bytes < 0 || bytes > bytesRemaining) throw WorkspaceReconciliationLimitException()
        bytesRemaining -= bytes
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
    ): Boolean = stamps[record.relativePath]?.matches(record, attributes) == true

    @Synchronized
    fun remember(
        record: WorkspaceFileRecord,
        attributes: BasicFileAttributes,
    ) {
        stamps[record.relativePath] = Stamp(record.id, record.sha256, attributes)
        if (stamps.size > capacity) stamps.remove(stamps.keys.first())
    }

    @Synchronized
    fun forget(path: String) {
        stamps.remove(path)
    }

    private class Stamp(
        private val id: String,
        private val hash: String,
        private val attributes: BasicFileAttributes,
    ) {
        fun matches(
            record: WorkspaceFileRecord,
            current: BasicFileAttributes,
        ): Boolean =
            record.id == id &&
                record.sha256 == hash &&
                record.sizeBytes == attributes.size() &&
                attributes.sameWorkspaceFileVersion(current)
    }
}
