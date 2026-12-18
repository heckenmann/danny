/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

import de.heckenmann.danny.agent.openai.OpenAiPromptFactory
import de.heckenmann.danny.agent.provider.ProviderToolCallbacks
import de.heckenmann.danny.model.ModelContinuationMedia
import de.heckenmann.danny.model.ModelContinuationMediaCollector
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import org.springframework.ai.chat.messages.AssistantMessage
import org.springframework.ai.chat.messages.UserMessage
import org.springframework.ai.chat.metadata.ChatGenerationMetadata
import org.springframework.ai.chat.metadata.ChatResponseMetadata
import org.springframework.ai.chat.model.ChatModel
import org.springframework.ai.chat.model.Generation
import org.springframework.ai.chat.prompt.Prompt
import org.springframework.ai.tool.ToolCallback
import org.springframework.ai.tool.definition.ToolDefinition
import reactor.core.publisher.Mono
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.ai.chat.model.ChatResponse as SpringChatResponse

class CanvasPreviewContinuationTest {
    @Test
    fun `vision preview reaches the next model prompt as decodable media`() {
        val callbacks = PreviewCallbacks()
        val request =
            ChatRequestContext(
                messages = listOf(Message("user", "inspect the drawing")),
                enabledTools = setOf(ToolId("canvas")),
                modelCapabilities = setOf("vision", "tools"),
                modelCapabilitiesComplete = true,
            )
        val prompt = OpenAiPromptFactory(callbacks).buildPrompt(request, "vision-model")
        val chatModel = mockk<ChatModel>()
        val sent = mutableListOf<Prompt>()
        every { chatModel.call(capture(sent)) }
            .returnsMany(
                toolResponse("vision-model"),
                response("vision-model", "The diagram is readable."),
            )

        val result = ToolCallingLoop().runReactive(chatModel, prompt, null, callbacks.tools, callbacks).block()!!

        val continuationMessage = sent[1].instructions.filterIsInstance<UserMessage>().last()
        val media = continuationMessage.media.single()
        assertEquals("The diagram is readable.", result.message.content)
        assertEquals("image/png", media.mimeType.toString())
        assertTrue((media.data as ByteArray).contentEquals(TEST_PNG))
        assertTrue(continuationMessage.text?.contains("revision 12") == true)
    }

    private class PreviewCallbacks : ProviderToolCallbacks {
        val tools = listOf(PreviewTool())

        override fun functionCallbacks(
            enabledTools: Set<ToolId>,
            context: Map<String, Any>,
        ): List<ToolCallback> = tools

        override fun executeToolCallRound(
            toolCalls: List<ProviderToolCall>,
            round: Int,
            parentAssistantTurnId: String?,
            enabledFunctionNames: Set<String>,
            context: Map<String, Any>,
        ): Mono<List<String>>? {
            val collector = context[ModelContinuationMediaCollector.CONTEXT_KEY] as? ModelContinuationMediaCollector ?: return null
            collector.add(ModelContinuationMedia("image/png", TEST_PNG, "Inspect preview at revision 12"))
            return Mono.just(toolCalls.map { "preview ready" })
        }
    }

    private class PreviewTool : ToolCallback {
        override fun getToolDefinition(): ToolDefinition =
            ToolDefinition
                .builder()
                .name("count_tool")
                .description("Returns a preview")
                .inputSchema("""{"type":"object"}""")
                .build()

        override fun call(toolInput: String): String = "preview ready"
    }

    private companion object {
        val TEST_PNG =
            Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/lWQAAAAASUVORK5CYII=",
            )

        fun response(
            model: String,
            content: String,
        ): SpringChatResponse {
            val generation = Generation(AssistantMessage(content), ChatGenerationMetadata.builder().finishReason("stop").build())
            return SpringChatResponse(listOf(generation), ChatResponseMetadata.builder().model(model).build())
        }

        fun toolResponse(model: String): SpringChatResponse {
            val toolCall = AssistantMessage.ToolCall("inspect-1", "function", "count_tool", "{}")
            val message =
                AssistantMessage
                    .builder()
                    .content("")
                    .toolCalls(listOf(toolCall))
                    .build()
            val generation = Generation(message, ChatGenerationMetadata.builder().finishReason("tool_calls").build())
            return SpringChatResponse(listOf(generation), ChatResponseMetadata.builder().model(model).build())
        }
    }
}
