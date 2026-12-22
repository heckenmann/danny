/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.knowledge.WorkspaceFileStore

internal class FakeWorkspaceFileStore : WorkspaceFileStore {
    private val records = linkedMapOf<String, WorkspaceFileRecord>()

    override fun saveWorkspaceFile(record: WorkspaceFileRecord) {
        records[record.id] = record
    }

    override fun listWorkspaceFiles(): List<WorkspaceFileRecord> = records.values.sortedByDescending(WorkspaceFileRecord::importedAt)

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
