/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge

import de.heckenmann.danny.agent.config.AgentToolConfigService
import de.heckenmann.danny.agent.config.SubAgentToolConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@de.heckenmann.danny.testsupport.DatabaseTest
class KnowledgeDbSubAgentConfigTest {
    @Test
    fun `sub agent config crud persists tool ids`() {
        val db =
            de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
                .create("jdbc:h2:mem:test")
        val service = AgentToolConfigService(db)
        val config =
            SubAgentToolConfig(
                id = "custom",
                name = "Custom",
                description = "Custom config",
                model = "test-model",
                systemPrompt = "Be precise.",
                tools = listOf("file:read", "terminal"),
                maxTurns = 3,
                enabled = true,
            )

        service.save(config)

        val loaded = db.getSubAgentConfig("custom")
        assertNotNull(loaded)
        assertEquals(listOf("file:read", "terminal"), loaded.tools)
        assertEquals("test-model", loaded.model)
        assertTrue(db.listSubAgentConfigs().any { it.id == "custom" })
    }
}
