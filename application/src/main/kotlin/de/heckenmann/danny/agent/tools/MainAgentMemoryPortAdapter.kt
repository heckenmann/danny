/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.MainAgentMemoryEditResult
import de.heckenmann.danny.agent.tools.api.MainAgentMemoryPort
import de.heckenmann.danny.agent.tools.api.MainAgentMemorySnapshot
import de.heckenmann.danny.config.AppConfigBean
import de.heckenmann.danny.knowledge.MainAgentLongTermMemoryEdit
import de.heckenmann.danny.knowledge.MainAgentLongTermMemoryStore
import org.springframework.stereotype.Component

/** Adapts durable main-agent memory persistence to the provider-neutral tool boundary. */
@Component
class MainAgentMemoryPortAdapter(
    private val store: MainAgentLongTermMemoryStore,
    private val config: AppConfigBean,
) : MainAgentMemoryPort {
    override fun show(): MainAgentMemorySnapshot = store.snapshot().toToolSnapshot(config.maxMainAgentMemoryChars)

    override fun edit(
        content: String,
        expectedRevision: Long,
    ): MainAgentMemoryEditResult =
        when (val result = store.replace(content, expectedRevision, config.maxMainAgentMemoryChars)) {
            is MainAgentLongTermMemoryEdit.Saved ->
                MainAgentMemoryEditResult.Saved(
                    result.memory.toToolSnapshot(config.maxMainAgentMemoryChars),
                )
            is MainAgentLongTermMemoryEdit.Conflict ->
                MainAgentMemoryEditResult.Conflict(
                    result.memory.toToolSnapshot(config.maxMainAgentMemoryChars),
                )
        }
}

private fun de.heckenmann.danny.knowledge.MainAgentLongTermMemory.toToolSnapshot(limit: Int): MainAgentMemorySnapshot =
    MainAgentMemorySnapshot(content, revision, contentLength, limit)
