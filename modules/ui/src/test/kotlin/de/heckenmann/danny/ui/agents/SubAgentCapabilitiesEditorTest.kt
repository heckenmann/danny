/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.agents

import de.heckenmann.danny.protocol.ProviderAdapter
import de.heckenmann.danny.protocol.ProviderModel
import de.heckenmann.danny.protocol.ProviderProfile
import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Capability assignments must honor the same provider selection constraints as the dropdown. */
class SubAgentCapabilitiesEditorTest {
    private val enabled = setOf("CHAT", "VISION")
    private val assigned = mapOf("VISION" to "openai::vision")
    private val visionModel = ProviderModel("vision", capabilities = setOf("vision"))

    private fun profile(
        whitelist: Set<String> = emptySet(),
        blacklist: Set<String> = emptySet(),
    ) = ProviderProfile(
        id = "openai",
        name = "OpenAI",
        adapter = ProviderAdapter.OPENAI_COMPATIBLE,
        baseUrl = "https://api.openai.com",
        models = listOf(visionModel),
        modelWhitelist = whitelist,
        modelBlacklist = blacklist,
    )

    @Test
    fun `accepts an enabled and selectable specialized model`() {
        assertTrue(validCapabilityAssignments(enabled, assigned, listOf(profile())))
    }

    @Test
    fun `accepts an enabled capability that inherits its model`() {
        assertTrue(validCapabilityAssignments(enabled, emptyMap(), emptyList()))
    }

    @Test
    fun `rejects blocked or excluded capability models`() {
        assertFalse(validCapabilityAssignments(enabled, assigned, listOf(profile(blacklist = setOf("vision")))))
        assertFalse(validCapabilityAssignments(enabled, assigned, listOf(profile(whitelist = setOf("different")))))
    }
}
