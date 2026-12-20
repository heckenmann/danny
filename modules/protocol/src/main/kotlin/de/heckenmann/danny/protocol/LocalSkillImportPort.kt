/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

/** Desktop-only operations for a snapshot selected through the native folder picker. */
interface LocalSkillImportPort {
    /** Validates the selected bundle and describes any existing import without saving. */
    suspend fun preview(bundle: LocalSkillBundle): LocalSkillPreview

    /** Imports the previewed snapshot, returning its stable catalog ID. */
    suspend fun confirm(
        bundle: LocalSkillBundle,
        fingerprint: String,
        replacement: LocalSkillReplacement? = null,
    ): String
}

/**
 * Information returned by a read-only import preview.
 *
 * @property name Validated skill name.
 * @property description Validated description.
 * @property fingerprint Binds confirmation to the previewed snapshot.
 * @property entryCount Number of files and explicit directories.
 * @property totalBytes Number of file bytes.
 * @property existingImport Current replacement target, if present.
 */
data class LocalSkillPreview(
    val name: String,
    val description: String,
    val fingerprint: String,
    val entryCount: Int,
    val totalBytes: Int,
    val existingImport: LocalSkillReplacement?,
)

/**
 * Explicit destination for a replacement.
 *
 * @property skillId Stable catalog ID.
 * @property expectedRevision Catalog revision that was approved for replacement.
 */
data class LocalSkillReplacement(
    val skillId: String,
    val expectedRevision: Long,
)
