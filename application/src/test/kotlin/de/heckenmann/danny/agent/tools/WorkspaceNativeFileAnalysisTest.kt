/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.AgentConfig
import de.heckenmann.danny.agent.AgentManager
import de.heckenmann.danny.agent.ChatRequestContext
import de.heckenmann.danny.agent.ChatResponse
import de.heckenmann.danny.agent.LLMProvider
import de.heckenmann.danny.agent.Message
import de.heckenmann.danny.agent.SubAgent
import de.heckenmann.danny.workspace.WorkspaceFileService
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.ai.content.Media
import org.springframework.beans.factory.ObjectProvider
import reactor.core.publisher.Mono
import reactor.test.StepVerifier
import java.io.RandomAccessFile
import java.nio.file.Path
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkspaceNativeFileAnalysisTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun `native file tool sends managed bytes only after an explicit subscribed action`() {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), directory.resolve("data/db").toString())
        val record = files.createManagedFile("imports", "notes.txt", "private notes".toByteArray(), "text/plain")
        val provider = mockk<LLMProvider>()
        val source = mockk<ObjectProvider<LLMProvider>>()
        every { source.getObject() } returns provider
        val media = slot<Media>()
        val request = slot<ChatRequestContext>()
        every { provider.fileReactive(capture(media), capture(request)) } returns
            Mono.just(ChatResponse("selected", Message("assistant", "summary"), true))
        val tool = WorkspaceFileTool(WorkspaceFileToolPortAdapter(files, source))
        val result = tool.executeReactive("""{"action":"analyzeFile","id":"${record.id}","prompt":"summarize"}""", emptyMap())

        verify(exactly = 0) { provider.fileReactive(any(), any()) }
        StepVerifier
            .create(result)
            .assertNext {
                assertTrue(it.success)
                assertTrue(it.content.contains("summary"))
                assertFalse(it.content.contains("private notes"))
            }.verifyComplete()
        assertContentEquals("private notes".toByteArray(), media.captured.data as ByteArray)
        assertEquals(
            "summarize",
            request.captured.messages
                .single()
                .content,
        )
        assertEquals("notes.txt", media.captured.name)
        assertTrue(request.captured.enabledTools.isEmpty())
    }

    @Test
    fun `path escapes cannot trigger native file inference`() {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), directory.resolve("data/db").toString())
        val source = mockk<ObjectProvider<LLMProvider>>()
        val tool = WorkspaceFileTool(WorkspaceFileToolPortAdapter(files, source))

        StepVerifier
            .create(tool.executeReactive("""{"action":"analyzeFile","path":"../secret.txt","prompt":"read"}""", emptyMap()))
            .assertNext { assertFalse(it.success) }
            .verifyComplete()
        verify(exactly = 0) { source.getObject() }
    }

    @Test
    fun `native file analysis uses the authenticated subagent selection instead of the main conversation`() {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), directory.resolve("data/db").toString())
        val record = files.createManagedFile("imports", "notes.txt", "notes".toByteArray(), "text/plain")
        val source = mockk<ObjectProvider<LLMProvider>>()
        val provider = mockk<LLMProvider>()
        every { source.getObject() } returns provider
        val request = slot<ChatRequestContext>()
        every { provider.fileReactive(any(), capture(request)) } returns
            Mono.just(ChatResponse("assigned", Message("assistant", "summary"), true))
        val agents = mockk<AgentManager>()
        every { agents.getSubAgent("worker") } returns
            SubAgent("worker", "Worker", "analyst", config = AgentConfig(provider = "secondary", model = "assigned"))
        val tool = WorkspaceFileTool(WorkspaceFileToolPortAdapter(files, source, agents = agents))

        StepVerifier
            .create(
                tool.executeReactive(
                    """{"action":"analyzeFile","id":"${record.id}","prompt":"read"}""",
                    mapOf(
                        "agentId" to "worker",
                    ),
                ),
            ).assertNext { assertTrue(it.success) }
            .verifyComplete()

        assertEquals("secondary", request.captured.provider)
        assertEquals("assigned", request.captured.model)
    }

    @Test
    fun `files beyond the inline payload limit fail without obtaining a provider`() {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), directory.resolve("data/db").toString())
        val record = files.createManagedFile("imports", "large.txt", ByteArray(8 * 1024 * 1024 + 1), "text/plain")
        val source = mockk<ObjectProvider<LLMProvider>>()
        val tool = WorkspaceFileTool(WorkspaceFileToolPortAdapter(files, source))

        StepVerifier
            .create(tool.executeReactive("""{"action":"analyzeFile","id":"${record.id}","prompt":"read"}""", emptyMap()))
            .assertNext { assertFalse(it.success) }
            .verifyComplete()
        verify(exactly = 0) { source.getObject() }
    }

    @Test
    fun `workspace tool reads a large text prefix and rejects image payload without computing a digest`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, directory.resolve("data/db").toString())
        val path = files.workspaceRoot().resolve("large.txt")
        // Sparse input provides a real prefix while exercising limits beyond Int-sized files.
        RandomAccessFile(path.toFile(), "rw").use {
            it.write("known prefix".toByteArray())
            it.setLength(Int.MAX_VALUE.toLong() + 1)
        }
        val tool = WorkspaceFileTool(WorkspaceFileToolPortAdapter(files, mockk<ObjectProvider<LLMProvider>>()))

        val text = tool.execute("""{"action":"readText","path":"large.txt"}""")
        assertTrue(text.success)
        assertTrue("known prefix" in text.content)
        val image = tool.execute("""{"action":"imageBytes","path":"large.txt"}""")
        assertFalse(image.success)
        assertTrue(image.error.orEmpty().contains("limit"))
        assertNull(files.requireFileWithoutContent(null, "large.txt").sha256)
    }

    @Test
    fun `oversized direct workspace files are registered without hashing before rejection`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, directory.resolve("data/db").toString())
        val logicalSize = Int.MAX_VALUE.toLong() + 1
        // Sparse input exceeds both the payload limit and Int offsets without allocating the file.
        RandomAccessFile(files.workspaceRoot().resolve("large.bin").toFile(), "rw").use { it.setLength(logicalSize) }
        val source = mockk<ObjectProvider<LLMProvider>>()
        val tool = WorkspaceFileTool(WorkspaceFileToolPortAdapter(files, source))
        val byPath = """{"action":"analyzeFile","path":"large.bin","prompt":"read"}"""

        StepVerifier
            .create(tool.executeReactive(byPath, emptyMap()))
            .assertNext {
                assertFalse(it.success)
                assertTrue(it.error?.contains("8388608-byte limit") == true, it.error)
            }.verifyComplete()
        val record = store.listWorkspaceFiles().single()
        assertEquals(logicalSize, record.sizeBytes)
        assertNull(record.sha256)

        val byId = """{"action":"analyzeFile","id":"${record.id}","prompt":"read"}"""
        val synchronous = tool.execute(byId, emptyMap())
        assertFalse(synchronous.success)
        assertTrue(synchronous.error?.contains("8388608-byte limit") == true, synchronous.error)
        assertNull(store.listWorkspaceFiles().single().sha256)
        verify(exactly = 0) { source.getObject() }
    }
}
