/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.SkillToolPort
import de.heckenmann.danny.agent.tools.api.ToolSkillCreateResult
import de.heckenmann.danny.agent.tools.api.ToolSkillDeleteResult
import de.heckenmann.danny.agent.tools.api.ToolSkillDocument
import de.heckenmann.danny.agent.tools.api.ToolSkillSearchResult
import de.heckenmann.danny.agent.tools.api.ToolSkillSummary
import de.heckenmann.danny.agent.tools.api.ToolSkillUpdateResult
import de.heckenmann.danny.knowledge.SkillCreateResult
import de.heckenmann.danny.knowledge.SkillDeleteResult
import de.heckenmann.danny.knowledge.SkillRecord
import de.heckenmann.danny.knowledge.SkillSearchRecord
import de.heckenmann.danny.knowledge.SkillStore
import de.heckenmann.danny.knowledge.SkillUpdateResult
import org.springframework.stereotype.Component

/** Adapts application-owned skill persistence to the provider-neutral tool contract. */
@Component
class SkillToolPortAdapter(
    private val store: SkillStore,
) : SkillToolPort {
    override fun create(
        title: String,
        content: String,
    ): ToolSkillCreateResult =
        when (val result = store.createSkill(title, content)) {
            is SkillCreateResult.Created -> ToolSkillCreateResult.Created(result.skill.toToolSummary())
            is SkillCreateResult.Duplicate -> ToolSkillCreateResult.Duplicate(result.skill.toToolSummary())
        }

    override fun search(
        query: String,
        limit: Int,
    ): List<ToolSkillSearchResult> = store.searchSkills(query, limit).map(SkillSearchRecord::toToolResult)

    override fun read(
        id: String,
        isCancelled: () -> Boolean,
    ): ToolSkillDocument? = store.readSkill(id, isCancelled)?.let { ToolSkillDocument(it.toToolSummary(), it.content) }

    override fun update(
        id: String,
        expectedRevision: Long,
        title: String,
        content: String,
    ): ToolSkillUpdateResult =
        when (val result = store.updateSkill(id, expectedRevision, title, content)) {
            is SkillUpdateResult.Updated -> ToolSkillUpdateResult.Updated(result.skill.toToolSummary())
            is SkillUpdateResult.Conflict -> ToolSkillUpdateResult.Conflict(result.skill.toToolSummary())
            is SkillUpdateResult.Duplicate -> ToolSkillUpdateResult.Duplicate(result.skill.toToolSummary())
            SkillUpdateResult.NotFound -> ToolSkillUpdateResult.NotFound
        }

    override fun delete(
        id: String,
        expectedRevision: Long,
    ): ToolSkillDeleteResult =
        when (val result = store.deleteSkill(id, expectedRevision)) {
            is SkillDeleteResult.Deleted ->
                ToolSkillDeleteResult.Deleted(
                    result.id,
                    result.title,
                    result.revision,
                    result.deletedAt.toString(),
                )
            is SkillDeleteResult.Conflict -> ToolSkillDeleteResult.Conflict(result.skill.toToolSummary())
            SkillDeleteResult.NotFound -> ToolSkillDeleteResult.NotFound
        }
}

private fun SkillRecord.toToolSummary(): ToolSkillSummary =
    ToolSkillSummary(id, title, createdAt.toString(), updatedAt.toString(), revision, readCount, lastReadAt?.toString())

private fun SkillSearchRecord.toToolResult(): ToolSkillSearchResult =
    ToolSkillSearchResult(id, title, snippet, updatedAt.toString(), revision, readCount, lastReadAt?.toString())
