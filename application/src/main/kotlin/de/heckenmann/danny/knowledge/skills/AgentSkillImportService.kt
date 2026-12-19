/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import de.heckenmann.danny.workspace.WorkspaceFilePaths
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.dao.DuplicateKeyException
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.stereotype.Service
import java.nio.file.Path

/**
 * Metadata for a local bundle preview, without exposing instructions or host paths.
 *
 * @property name Validated name taken from SKILL.md.
 * @property description Searchable description taken from SKILL.md.
 */
internal data class AgentSkillImportPreview(
    val name: String,
    val description: String,
)

/**
 * Explicit target for a re-import. Both fields must still match at commit time.
 *
 * @property skillId Stable catalog ID of the existing import.
 * @property expectedRevision Version shown when the user chose to replace it.
 */
internal data class AgentSkillImportReplacement(
    val skillId: String,
    val expectedRevision: Long,
)

/** Coordinates local skill imports. Caller must run confirmation off the event-loop thread. */
@Service
internal class AgentSkillImportService(
    databaseClient: DatabaseClient,
    @Qualifier("serverDataRoot") private val serverDataRoot: Path,
) {
    private val catalog = ImportedSkillCatalog(databaseClient)

    /** Validates for display without modifying the workspace or catalog. */
    fun preview(
        directoryName: String,
        entries: List<AgentSkillBundleEntry>,
    ): AgentSkillImportPreview {
        val manifest = validateAgentSkillBundle(directoryName, entries).manifest
        return AgentSkillImportPreview(manifest.name, manifest.description)
    }

    /** Call only after explicit user confirmation of the displayed bundle and optional replacement target. */
    fun importConfirmed(
        directoryName: String,
        entries: List<AgentSkillBundleEntry>,
        replacement: AgentSkillImportReplacement? = null,
    ): String {
        val storage = AgentSkillBundleStorage(WorkspaceFilePaths.workspaceRoot(serverDataRoot))
        val staged = storage.store(directoryName, entries)
        try {
            if (replacement == null) {
                return requireNotNull(catalog.insert(staged).block())
            }
            if (catalog.replace(replacement.skillId, replacement.expectedRevision, staged).block() == true) {
                return replacement.skillId
            }
        } catch (_: DuplicateKeyException) {
            discardRejected(storage, staged, "A skill with this bundle name is already imported.")
        }
        // Old revisions can still be in use by readers. Keep them; only a rejected staged revision is disposable.
        // On an unexpected database/connection error, do not delete data whose commit outcome may be unknown.
        discardRejected(storage, staged, "The imported skill changed or does not match the selected bundle.")
    }

    private fun discardRejected(
        storage: AgentSkillBundleStorage,
        staged: StoredAgentSkillBundle,
        message: String,
    ): Nothing {
        val rejection = IllegalArgumentException(message)
        runCatching { storage.discardUnregistered(staged) }.onFailure(rejection::addSuppressed)
        throw rejection
    }
}
