/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

/** Server-owned reusable Markdown skill catalog used by the skills panel. */
interface SkillPort {
    /** Lists skills, optionally matching the title and indexed Markdown content. */
    fun search(
        query: String = "",
        limit: Int = 25,
    ): List<SkillSearchResult>

    /** Loads a complete skill without changing its model-read statistics. */
    fun get(id: String): SkillDocument?

    /** Creates a skill or returns the exact duplicate already stored. */
    fun create(
        title: String,
        content: String,
    ): SkillCreateResult

    /** Updates a skill only when its revision is still current. */
    fun update(
        id: String,
        expectedRevision: Long,
        title: String,
        content: String,
    ): SkillUpdateResult

    /** Deletes a skill only when its revision is still current. */
    fun delete(
        id: String,
        expectedRevision: Long,
    ): SkillDeleteResult
}

/** Bounded metadata returned by skill search and catalog listings. */
data class SkillSearchResult(
    /** Persistent identifier used to open, edit, or remove the skill. */
    val id: String,
    /** Display title returned to the catalog or search view. */
    val title: String,
    /** Short preview excerpt rather than the complete document. */
    val snippet: String,
    /** Timestamp of the most recent saved edit. */
    val updatedAt: String,
    /** Revision used to detect stale updates and deletes. */
    val revision: Long,
    /** Number of recorded reads since the skill was created. */
    val readCount: Long,
    /** Timestamp of the most recent recorded read, if any. */
    val lastReadAt: String?,
    /** Imported bundle instructions cannot be edited or deleted as a native note. */
    val imported: Boolean = false,
)

/** Complete Markdown document shown in the skill detail view. */
data class SkillDocument(
    /** Catalog metadata associated with this document revision. */
    val summary: SkillSearchResult,
    /** Complete Markdown source of the skill. */
    val content: String,
)

/** Result of creating a skill. */
sealed interface SkillCreateResult {
    /** A new skill was persisted. */
    data class Created(
        /** Metadata of the newly persisted skill. */
        val skill: SkillSearchResult,
    ) : SkillCreateResult

    /** An exact content duplicate already exists. */
    data class Duplicate(
        /** Existing catalog entry with the same content. */
        val skill: SkillSearchResult,
    ) : SkillCreateResult
}

/** Result of updating a skill. */
sealed interface SkillUpdateResult {
    /** The update was persisted. */
    data class Updated(
        /** Metadata reflecting the saved revision. */
        val skill: SkillSearchResult,
    ) : SkillUpdateResult

    /** The editor used a stale revision. */
    data class Conflict(
        /** Latest metadata supplied so the editor can resolve the conflict. */
        val skill: SkillSearchResult,
    ) : SkillUpdateResult

    /** Equivalent content already exists under another skill ID. */
    data class Duplicate(
        /** Other catalog entry with equivalent content. */
        val skill: SkillSearchResult,
    ) : SkillUpdateResult

    /** The skill no longer exists. */
    data object NotFound : SkillUpdateResult
}

/** Result of deleting a skill. */
sealed interface SkillDeleteResult {
    /** The skill was deleted. */
    data class Deleted(
        /** Identifier of the entry that was removed. */
        val id: String,
        /** Last title of the deleted entry. */
        val title: String,
        /** Revision of the deleted entry. */
        val revision: Long,
    ) : SkillDeleteResult

    /** The delete request used a stale revision. */
    data class Conflict(
        /** Current metadata of the entry that was not deleted. */
        val skill: SkillSearchResult,
    ) : SkillDeleteResult

    /** The skill no longer exists. */
    data object NotFound : SkillDeleteResult
}
