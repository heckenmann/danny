/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.AgentConfig
import de.heckenmann.danny.agent.AgentManager
import de.heckenmann.danny.agent.ChatResponse
import de.heckenmann.danny.agent.LLMProvider
import de.heckenmann.danny.agent.Message
import de.heckenmann.danny.agent.ModelSelection
import de.heckenmann.danny.agent.SubAgent
import de.heckenmann.danny.agent.provider.ModelCapability
import de.heckenmann.danny.agent.tools.api.ToolImageAnalysis
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.ObjectProvider
import reactor.core.publisher.Mono
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Checks the provider routing shared by workspace images and imported skill images. */
class ProviderManagedImageAnalysisTest {
    private val provider = mockk<LLMProvider>()
    private val providerSource = mockk<ObjectProvider<LLMProvider>>()
    private val agents = mockk<AgentManager>()
    private val images = ProviderManagedImageAnalysis(providerSource, agents)
    private val image = byteArrayOf(1, 2, 3)
    private val prompt = "Describe the approved image."
    private val response = ChatResponse("fixture-vision", Message("assistant", "One icon."), true)

    init {
        every { providerSource.getObject() } returns provider
    }

    @Test
    fun `Danny sends raw bytes through the default vision route`() {
        val sent = slot<ByteArray>()
        every { provider.visionReactive(capture(sent), prompt) } returns Mono.just(response)

        assertEquals(ToolImageAnalysis("fixture-vision", "One icon."), images.analyze(image, prompt, null).block())
        assertContentEquals(image, sent.captured)
        verify(exactly = 0) { agents.getSubAgent(any()) }
    }

    @Test
    fun `Expert uses its assigned vision provider and model instead of the task default`() {
        val config =
            AgentConfig(
                provider = "ollama",
                model = "text-model",
                enabledCapabilities = setOf(ModelCapability.CHAT, ModelCapability.VISION),
                capabilityModels = mapOf(ModelCapability.VISION to "openai::vision-model"),
            )
        registerExpert(config)
        val sent = slot<ByteArray>()
        val selection = slot<ModelSelection>()
        every { provider.visionReactive(capture(sent), prompt, capture(selection), false) } returns Mono.just(response)

        assertEquals(ToolImageAnalysis("fixture-vision", "One icon."), images.analyze(image, prompt, "expert").block())
        assertContentEquals(image, sent.captured)
        assertEquals("openai", selection.captured.provider)
        assertEquals("vision-model", selection.captured.model)
    }

    @Test
    fun `Expert with vision enabled but no assignment can use the task default`() {
        val config =
            AgentConfig(
                provider = "ollama",
                model = "fallback",
                enabledCapabilities = setOf(ModelCapability.CHAT, ModelCapability.VISION),
            )
        registerExpert(config)
        val selection = slot<ModelSelection>()
        every { provider.visionReactive(any(), prompt, capture(selection), true) } returns Mono.just(response)

        assertEquals(ToolImageAnalysis("fixture-vision", "One icon."), images.analyze(image, prompt, "expert").block())
        assertEquals("ollama", selection.captured.provider)
        assertEquals("fallback", selection.captured.model)
    }

    @Test
    fun `Expert without vision never sends the image to the provider`() {
        registerExpert(AgentConfig(enabledCapabilities = setOf(ModelCapability.CHAT)))

        val error = assertFailsWith<IllegalStateException> { images.analyze(image, prompt, "expert").block() }

        assertTrue(error.message.orEmpty().contains("Enable the VISION capability"))
        verify(exactly = 0) { provider.visionReactive(any(), any()) }
        verify(exactly = 0) { provider.visionReactive(any(), any(), any<ModelSelection>(), any()) }
    }

    private fun registerExpert(config: AgentConfig) {
        every { agents.getSubAgent("expert") } returns SubAgent(id = "expert", name = "Expert", role = "Analyze images", config = config)
    }
}
