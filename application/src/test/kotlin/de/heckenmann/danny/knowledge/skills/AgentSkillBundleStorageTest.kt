/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Checks that revision storage keeps exact bytes and never overwrites an earlier bundle. */
class AgentSkillBundleStorageTest {
    @TempDir
    lateinit var workspace: Path

    @Test
    fun `stores files and empty folders without running scripts or replacing an earlier revision`() {
        val storage = AgentSkillBundleStorage(workspace)
        val marker = workspace.resolve("script-executed")
        val script = "#!/bin/sh\n# Test asset, never executed.\ntouch script-executed\n".encodeToByteArray()
        val manifest = "---\r\nname: sample\r\ndescription: Example\r\n---\r\nInstructions".encodeToByteArray()
        val entries =
            listOf(
                AgentSkillBundleEntry("SKILL.md", manifest),
                AgentSkillBundleEntry("scripts/test.sh", script),
                AgentSkillBundleEntry("assets/empty", null),
            )
        val old = storage.store("sample", entries)
        val updated = storage.store("sample", entries + AgentSkillBundleEntry("references/new.txt", byteArrayOf(42)))

        val oldRoot = workspace.resolve(old.workspaceRelativePath)
        assertEquals("sample", updated.manifest.name)
        assertNotEquals(old.workspaceRelativePath, updated.workspaceRelativePath)
        assertContentEquals(manifest, Files.readAllBytes(oldRoot.resolve("SKILL.md")))
        assertContentEquals(script, Files.readAllBytes(oldRoot.resolve("scripts/test.sh")))
        assertTrue(Files.isDirectory(oldRoot.resolve("assets/empty")))
        assertFalse(Files.exists(oldRoot.resolve("references/new.txt")))
        assertFalse(Files.exists(marker))
    }

    @Test
    fun `rejects invalid input before creating workspace storage`() {
        val storage = AgentSkillBundleStorage(workspace)

        assertFailsWith<IllegalArgumentException> { storage.store("sample", listOf(AgentSkillBundleEntry("../outside", byteArrayOf()))) }
        assertFalse(Files.exists(workspace.resolve("skills")))
    }

    @Test
    fun `rejects a linked managed storage directory`() {
        val outside = Files.createDirectory(workspace.resolve("outside"))
        val link = workspace.resolve("skills")
        assumeTrue(runCatching { Files.createSymbolicLink(link, outside) }.isSuccess)
        val manifest = AgentSkillBundleEntry("SKILL.md", "---\nname: sample\ndescription: Example\n---\nInstructions".encodeToByteArray())

        assertFailsWith<IllegalArgumentException> { AgentSkillBundleStorage(workspace).store("sample", listOf(manifest)) }
        assertEquals(0L, Files.list(outside).use { it.count() })
    }

    @Test
    fun `reads only regular files in the chosen revision after reopening storage`() {
        val manifest = AgentSkillBundleEntry("SKILL.md", "---\nname: sample\ndescription: Example\n---\nInstructions".encodeToByteArray())
        val storage = AgentSkillBundleStorage(workspace)
        val first = storage.store("sample", listOf(manifest, AgentSkillBundleEntry("references/a.txt", byteArrayOf(12))))
        val second = storage.store("sample", listOf(manifest, AgentSkillBundleEntry("references/b.txt", byteArrayOf(42))))
        val reopened = AgentSkillBundleStorage(workspace)

        assertEquals("Instructions", reopened.readManifest("sample", first.workspaceRelativePath).instructions)
        assertContentEquals(byteArrayOf(12), reopened.readResource(first.workspaceRelativePath, "references/a.txt"))
        assertFailsWith<IllegalArgumentException> { reopened.readResource(first.workspaceRelativePath, "references/b.txt") }
        val sibling = second.workspaceRelativePath.substringAfterLast('/')
        assertFailsWith<IllegalArgumentException> { reopened.readResource(first.workspaceRelativePath, "../$sibling/references/b.txt") }
        assertFailsWith<IllegalArgumentException> { reopened.readResource("skills/.revisions", "SKILL.md") }
    }

    @Test
    fun `rejects linked children and files that became oversized`() {
        val manifest = AgentSkillBundleEntry("SKILL.md", "---\nname: sample\ndescription: Example\n---\nInstructions".encodeToByteArray())
        val storage = AgentSkillBundleStorage(workspace)
        val stored = storage.store("sample", listOf(manifest))
        val root = workspace.resolve(stored.workspaceRelativePath)
        Files.write(root.resolve("large.txt"), ByteArray(4 * 1024 * 1024 + 1))
        assertFailsWith<IllegalArgumentException> { storage.readResource(stored.workspaceRelativePath, "large.txt") }
        val outside = Files.createDirectory(workspace.resolve("outside"))
        Files.write(outside.resolve("private.txt"), byteArrayOf(42))
        assumeTrue(runCatching { Files.createSymbolicLink(root.resolve("linked-dir"), outside) }.isSuccess)
        Files.createSymbolicLink(root.resolve("linked-file"), outside.resolve("private.txt"))
        assertFailsWith<IllegalArgumentException> { storage.readResource(stored.workspaceRelativePath, "linked-dir/private.txt") }
        assertFailsWith<IllegalArgumentException> { storage.readResource(stored.workspaceRelativePath, "linked-file") }
    }
}
