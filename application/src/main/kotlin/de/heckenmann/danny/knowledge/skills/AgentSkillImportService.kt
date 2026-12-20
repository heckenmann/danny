/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import de.heckenmann.danny.protocol.LocalSkillBundleLimits
import de.heckenmann.danny.workspace.ImageHeaderReader
import de.heckenmann.danny.workspace.WorkspaceFilePaths
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.dao.DuplicateKeyException
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.stereotype.Service
import java.io.DataOutputStream
import java.io.OutputStream
import java.nio.charset.CharacterCodingException
import java.nio.file.Path
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID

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

/**
 * Server-validated preview for a desktop snapshot.
 *
 * @property metadata Name and description displayed before confirmation.
 * @property fingerprint Fingerprint of the exact paths, types and bytes to confirm.
 * @property existingImport Versioned replacement target, if this import already exists.
 */
internal data class AgentSkillTransferPreview(
    val metadata: AgentSkillImportPreview,
    val fingerprint: String,
    val existingImport: AgentSkillImportReplacement?,
)

/** Read-only model resource content for a particular imported revision. */
internal data class ImportedSkillText(
    /** Catalog revision supplying the bytes. */
    val revision: Long,
    /** Strict UTF-8 text from the requested file. */
    val text: String,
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

    /** Displays the validated transfer and its current catalog version without writing any files. */
    fun previewTransfer(bundle: ValidatedAgentSkillBundle): AgentSkillTransferPreview =
        AgentSkillTransferPreview(
            AgentSkillImportPreview(bundle.manifest.name, bundle.manifest.description),
            bundle.snapshotFingerprint(),
            catalog.replacementFor(bundle.manifest.name).block(),
        )

    /** Accepts only the same snapshot previewed by the desktop and an explicit, versioned replacement. */
    fun confirmTransfer(
        bundle: ValidatedAgentSkillBundle,
        previewFingerprint: String,
        replacement: AgentSkillImportReplacement?,
        isCancelled: () -> Boolean = { false },
    ): String {
        require(previewFingerprint == bundle.snapshotFingerprint()) { "The skill bundle changed; preview it again before importing." }
        if (isCancelled()) throw InterruptedException("Skill bundle import was cancelled.")
        return storeBundle(bundle.manifest.name, bundle.entries, replacement) {
            if (isCancelled()) throw InterruptedException("Skill bundle import was cancelled.")
        }
    }

    /** Imports an authorized workspace snapshot without any ability to request replacement. */
    fun importFromWorkspace(
        sourcePath: String,
        requireAccess: () -> Unit,
        isCancelled: () -> Boolean,
    ): String {
        fun ensureActiveAccess() {
            if (isCancelled()) throw InterruptedException("Skill bundle import was cancelled.")
            requireAccess()
        }
        ensureActiveAccess()
        val bundle = readWorkspaceSkillFolder(WorkspaceFilePaths.workspaceRoot(serverDataRoot), sourcePath, isCancelled)
        ensureActiveAccess()
        return storeBundle(bundle.manifest.name, bundle.entries, null, ::ensureActiveAccess)
    }

    /** Resolves a bounded UTF-8 resource, never executing scripts or returning arbitrary binary data. */
    fun readTextResource(
        id: String,
        relativePath: String,
    ): ImportedSkillText? {
        val resource = readModelResource(id, relativePath, MODEL_RESOURCE_LIMIT) ?: return null
        val text =
            try {
                resource.bytes.decodeToString(throwOnInvalidSequence = true)
            } catch (_: CharacterCodingException) {
                throw IllegalArgumentException("Only UTF-8 text resources are supported.")
            }
        require('\u0000' !in text) { "Only UTF-8 text resources are supported." }
        return ImportedSkillText(resource.revision, text)
    }

    /** Resolves one bounded image within the active skill revision, without revealing its host path. */
    fun readImageResource(
        id: String,
        relativePath: String,
    ): ImportedSkillResource? {
        val resource = readModelResource(id, relativePath, LocalSkillBundleLimits.MAX_FILE_BYTES) ?: return null
        val dimensions =
            runCatching { ImageHeaderReader.dimensions(resource.bytes) }.getOrElse {
                throw IllegalArgumentException("Only PNG, JPEG, or GIF image resources are supported.")
            }
        require(dimensions.width > 0 && dimensions.height > 0) { "The skill image has invalid dimensions." }
        return resource
    }

    private fun readModelResource(
        id: String,
        relativePath: String,
        byteLimit: Int,
    ): ImportedSkillResource? {
        require(runCatching { UUID.fromString(id).toString() }.getOrNull() == id) { "Skill id must be a canonical UUID." }
        agentSkillPathComponents(relativePath)
        val workspace = WorkspaceFilePaths.workspaceRoot(serverDataRoot)
        return catalog.readActiveResource(id, relativePath, workspace, byteLimit).block()
    }

    /** Call only after explicit user confirmation of the displayed bundle and optional replacement target. */
    fun importConfirmed(
        directoryName: String,
        entries: List<AgentSkillBundleEntry>,
        replacement: AgentSkillImportReplacement? = null,
    ): String = storeBundle(directoryName, entries, replacement) {}

    private fun storeBundle(
        directoryName: String,
        entries: List<AgentSkillBundleEntry>,
        replacement: AgentSkillImportReplacement?,
        beforeCatalogWrite: () -> Unit,
    ): String {
        val storage = AgentSkillBundleStorage(WorkspaceFilePaths.workspaceRoot(serverDataRoot))
        val staged = storage.store(directoryName, entries)
        try {
            beforeCatalogWrite()
        } catch (rejection: Exception) {
            runCatching { storage.discardUnregistered(staged) }.onFailure(rejection::addSuppressed)
            throw rejection
        }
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

private const val MODEL_RESOURCE_LIMIT = 64 * 1024

/** The versioned digest encodes lengths and file types to make it independent of upload chunking and order. */
private fun ValidatedAgentSkillBundle.snapshotFingerprint(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    DataOutputStream(DigestOutputStream(OutputStream.nullOutputStream(), digest)).use { output ->
        output.writeUTF("danny-local-skill-bundle-v1")
        output.writeUTF(manifest.name)
        output.writeInt(entries.size)
        entries.sortedBy(AgentSkillBundleEntry::path).forEach { entry ->
            output.writeUTF(entry.path)
            val bytes = entry.bytes
            output.writeInt(bytes?.size ?: -1)
            if (bytes != null) output.write(bytes)
        }
    }
    return HexFormat.of().formatHex(digest.digest())
}
