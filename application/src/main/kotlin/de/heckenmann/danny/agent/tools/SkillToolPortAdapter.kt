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
import de.heckenmann.danny.agent.tools.api.ToolSkillImageAnalysis
import de.heckenmann.danny.agent.tools.api.ToolSkillResource
import de.heckenmann.danny.agent.tools.api.ToolSkillSearchResult
import de.heckenmann.danny.agent.tools.api.ToolSkillSummary
import de.heckenmann.danny.agent.tools.api.ToolSkillUpdateResult
import de.heckenmann.danny.knowledge.SkillCreateResult
import de.heckenmann.danny.knowledge.SkillDeleteResult
import de.heckenmann.danny.knowledge.SkillRecord
import de.heckenmann.danny.knowledge.SkillSearchRecord
import de.heckenmann.danny.knowledge.SkillStore
import de.heckenmann.danny.knowledge.SkillUpdateResult
import de.heckenmann.danny.knowledge.skills.AgentSkillImportService
import org.springframework.stereotype.Component

/** Adapts application-owned skill persistence to the provider-neutral tool contract. */
@Component
internal class SkillToolPortAdapter(
    private val store: SkillStore,
    private val imports: AgentSkillImportService? = null,
    private val images: ManagedImageAnalysis? = null,
) : SkillToolPort {
    override fun importBundle(
        sourcePath: String,
        requireAccess: () -> Unit,
        isCancelled: () -> Boolean,
    ): String = checkNotNull(imports).importFromWorkspace(sourcePath, requireAccess, isCancelled)

    override fun readResource(
        id: String,
        relativePath: String,
    ): ToolSkillResource? =
        checkNotNull(imports).readTextResource(id, relativePath)?.let { (revision, text) -> ToolSkillResource(revision, text) }

    override fun analyzeImageResource(
        id: String,
        relativePath: String,
        prompt: String,
        agentId: String?,
    ): ToolSkillImageAnalysis? {
        val resource = checkNotNull(imports).readImageResource(id, relativePath) ?: return null
        val vision = checkNotNull(images) { "Skill image analysis is unavailable." }
        val analysis = checkNotNull(vision.analyze(resource.bytes, prompt, agentId).block()) { "Vision provider returned no response." }
        return ToolSkillImageAnalysis(resource.revision, analysis)
    }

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
