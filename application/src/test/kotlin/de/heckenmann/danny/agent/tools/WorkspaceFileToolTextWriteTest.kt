/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.LLMProvider
import de.heckenmann.danny.workspace.WorkspaceFileService
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.support.StaticListableBeanFactory
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Exercises the public model tool write contract without a network or model dependency. */
class WorkspaceFileToolTextWriteTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `model write defaults to create-only and replace requires an observed revision`() {
        val dbPath = root.resolve("data/danny.db").toString()
        val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
        val tool =
            WorkspaceFileTool(WorkspaceFileToolPortAdapter(service, StaticListableBeanFactory().getBeanProvider(LLMProvider::class.java)))
        val create = """{"action":"writeText","path":"notes.txt","content":"original"}"""
        val read = """{"action":"readText","path":"notes.txt","includeRevision":true}"""
        assertTrue(tool.execute(create).success)
        assertFalse(tool.execute(create).success)
        val current = Json.parseToJsonElement(tool.execute(read).content).jsonObject
        assertEquals("original", current["content"]?.jsonPrimitive?.content)
        val revision = current["revision"]!!.jsonPrimitive.content
        val replace =
            """{"action":"writeText","path":"notes.txt","content":"newest","writeIntent":"replace","expectedRevision":"$revision"}"""
        val noRevision = """{"action":"writeText","path":"notes.txt","content":"newest","writeIntent":"replace"}"""
        val noIntent = """{"action":"writeText","path":"notes.txt","content":"newest","expectedRevision":"$revision"}"""
        assertFalse(tool.execute(noRevision).success)
        assertFalse(tool.execute(noIntent).success)
        assertTrue(tool.execute(replace).success)
        val stale = tool.execute(replace.replace("newest", "stale"))
        assertFalse(stale.success)
        assertTrue(stale.error.orEmpty().startsWith("WRITE_CONFLICT:"))
        assertEquals("newest", Files.readString(service.workspaceRoot().resolve("notes.txt")))
    }
}
