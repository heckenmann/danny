/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.api

import kotlinx.serialization.Serializable

/** Metadata returned for one reusable skill. */
@Serializable
data class ToolSkillSummary(
    /** Persistent identifier used for subsequent skill operations. */
    val id: String,
    /** Display title of the stored skill. */
    val title: String,
    /** Timestamp when the skill was first stored. */
    val createdAt: String,
    /** Timestamp of the most recent saved edit. */
    val updatedAt: String,
    /** Revision required for a conditional update or deletion. */
    val revision: Long,
    /** Number of successful reads recorded for the skill. */
    val readCount: Long,
    /** Timestamp of the most recent recorded read, if any. */
    val lastReadAt: String?,
)

/** Indexed search result returned by the skills tool. */
@Serializable
data class ToolSkillSearchResult(
    /** Persistent identifier to use when opening the search hit. */
    val id: String,
    /** Display title returned with the match. */
    val title: String,
    /** Short excerpt from the indexed title or Markdown content. */
    val snippet: String,
    /** Timestamp of the latest saved edit reflected by the hit. */
    val updatedAt: String,
    /** Revision of the skill represented by the result. */
    val revision: Long,
    /** Number of recorded reads visible in the search result. */
    val readCount: Long,
    /** Timestamp of the last recorded read, when available. */
    val lastReadAt: String?,
)

/** Text from a single imported resource and the active revision that supplied it. */
data class ToolSkillResource(
    /** Catalog revision used to resolve the resource. */
    val revision: Long,
    /** Bounded UTF-8 data, never executed by the tool. */
    val text: String,
)

/** Vision result for an image in a particular imported revision. */
data class ToolSkillImageAnalysis(
    /** Catalog revision that supplied the image. */
    val revision: Long,
    /** Model and text returned by the configured vision capability. */
    val analysis: ToolImageAnalysis,
)

/** Complete skill Markdown returned by a successful model read. */
@Serializable
data class ToolSkillDocument(
    /** Metadata for the skill returned by the read operation. */
    val summary: ToolSkillSummary,
    /** Complete Markdown source returned by the read operation. */
    val content: String,
)

/** Result of a create operation exposed to the model tool. */
sealed interface ToolSkillCreateResult {
    /** A new skill was created. */
    data class Created(
        /** Metadata of the newly created skill. */
        val skill: ToolSkillSummary,
    ) : ToolSkillCreateResult

    /** An exact duplicate already exists. */
    data class Duplicate(
        /** Existing entry whose contents match the create request. */
        val skill: ToolSkillSummary,
    ) : ToolSkillCreateResult
}

/** Result of an update operation exposed to the model tool. */
sealed interface ToolSkillUpdateResult {
    /** The skill was updated. */
    data class Updated(
        /** Metadata of the skill after the update was saved. */
        val skill: ToolSkillSummary,
    ) : ToolSkillUpdateResult

    /** The expected revision was stale. */
    data class Conflict(
        /** Current saved metadata to use when resolving the stale edit. */
        val skill: ToolSkillSummary,
    ) : ToolSkillUpdateResult

    /** The requested content already exists under another ID. */
    data class Duplicate(
        /** Different skill that already contains the requested content. */
        val skill: ToolSkillSummary,
    ) : ToolSkillUpdateResult

    /** The requested ID does not exist. */
    data object NotFound : ToolSkillUpdateResult
}

/** Result of a delete operation exposed to the model tool. */
sealed interface ToolSkillDeleteResult {
    /** The skill was deleted. */
    data class Deleted(
        /** Persistent identifier of the skill that was removed. */
        val id: String,
        /** Last stored title of the deleted skill. */
        val title: String,
        /** Last stored revision of the deleted skill. */
        val revision: Long,
        /** Timestamp when the deletion was recorded. */
        val deletedAt: String,
    ) : ToolSkillDeleteResult

    /** The expected revision was stale. */
    data class Conflict(
        /** Current metadata of the skill that was not removed. */
        val skill: ToolSkillSummary,
    ) : ToolSkillDeleteResult

    /** The requested ID does not exist. */
    data object NotFound : ToolSkillDeleteResult
}

/** Server-owned skill capability used by the model-facing skills tool. */
interface SkillToolPort {
    /** Imports a new bundle from the active workspace, never replacing an existing entry. */
    fun importBundle(
        sourcePath: String,
        requireAccess: () -> Unit,
        isCancelled: () -> Boolean,
    ): String = error("Workspace skill import is unavailable.")

    /** Reads one bounded text resource by imported skill ID and bundle-relative path. */
    fun readResource(
        id: String,
        relativePath: String,
    ): ToolSkillResource? = null

    /** Sends an explicitly requested imported image to the configured vision model. */
    fun analyzeImageResource(
        id: String,
        relativePath: String,
        prompt: String,
        agentId: String?,
    ): ToolSkillImageAnalysis? = null

    /** Creates a skill or returns metadata for an exact duplicate. */
    fun create(
        title: String,
        content: String,
    ): ToolSkillCreateResult

    /** Searches indexed skill title and Markdown content. */
    fun search(
        query: String,
        limit: Int,
    ): List<ToolSkillSearchResult>

    /** Reads one skill and records the successful model read. */
    fun read(
        id: String,
        isCancelled: () -> Boolean = { false },
    ): ToolSkillDocument?

    /** Updates a skill with optimistic revision checking. */
    fun update(
        id: String,
        expectedRevision: Long,
        title: String,
        content: String,
    ): ToolSkillUpdateResult

    /** Deletes a skill with optimistic revision checking. */
    fun delete(
        id: String,
        expectedRevision: Long,
    ): ToolSkillDeleteResult
}
