/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Exercises the input contract without granting filesystem or script execution access. */
class AgentSkillBundleTest {
    private val manifest =
        AgentSkillBundleEntry("SKILL.md", "---\nname: example\ndescription: Example\n---\nInstructions".encodeToByteArray())

    @Test
    fun `preserves bytes nested file layout and empty directories`() {
        val script = AgentSkillBundleEntry("scripts/check.sh", "#!/bin/sh\n# Test asset, never executed.\nexit 1\n".encodeToByteArray())
        val original = listOf(manifest, script, AgentSkillBundleEntry("assets/empty", null))
        val bundle = validateAgentSkillBundle("example", original)

        assertEquals("example", bundle.manifest.name)
        assertEquals(original.map { it.path }, bundle.entries.map { it.path })
        assertContentEquals(script.bytes, bundle.entries[1].bytes)
        assertEquals(null, bundle.entries[2].bytes)
    }

    @Test
    fun `rejects path traversal device names and alternate streams`() {
        listOf("../secret", "/root", "src/./file", "src//file", "a\\b", "C:/file", "file:stream", "aux.txt", "a/name.").forEach { path ->
            assertFailsWith<IllegalArgumentException>(path) {
                validateAgentSkillBundle("example", listOf(manifest, AgentSkillBundleEntry(path, byteArrayOf())))
            }
        }
    }

    @Test
    fun `rejects aliases duplicate entries and file directory collisions`() {
        listOf(
            listOf("Assets/a", "assets/b"),
            listOf("référence/x", "re\u0301fe\u0301rence/y"),
            listOf("assets/a", "assets/a"),
            listOf("assets", "assets/a"),
            listOf("skill.md", "notes.md"),
        ).forEach { paths ->
            assertFailsWith<IllegalArgumentException>(paths.toString()) {
                validateAgentSkillBundle("example", listOf(manifest) + paths.map { AgentSkillBundleEntry(it, byteArrayOf()) })
            }
        }
    }

    @Test
    fun `rejects missing root manifest and oversize transfers`() {
        val fourMiB = ByteArray(4 * 1024 * 1024)
        assertFailsWith<IllegalArgumentException> { validateAgentSkillBundle("example", emptyList()) }
        assertFailsWith<IllegalArgumentException> {
            validateAgentSkillBundle("example", listOf(manifest, AgentSkillBundleEntry("oversize", fourMiB.copyOf(fourMiB.size + 1))))
        }
        assertFailsWith<IllegalArgumentException> {
            validateAgentSkillBundle("example", listOf(manifest) + (1..4).map { AgentSkillBundleEntry("file-$it", fourMiB) })
        }
        assertFailsWith<IllegalArgumentException> {
            validateAgentSkillBundle("example", listOf(manifest) + (1..256).map { AgentSkillBundleEntry("file-$it", byteArrayOf()) })
        }
    }
}
