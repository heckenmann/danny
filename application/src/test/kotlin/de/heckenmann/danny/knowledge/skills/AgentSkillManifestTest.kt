/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Checks the manifest format and rejects invalid or unsafe YAML before it reaches the catalog. */
class AgentSkillManifestTest {
    @Test
    fun `reads folded YAML and line endings without interpreting optional tool metadata`() {
        val content =
            """
            ---
            name: sample-skill
            description: >-
              Find examples
              offline.
            allowed-tools: Bash
            metadata:
              author: example
            ---
            # Instructions
            Read references/example.md.
            """.trimIndent()
        val manifest = parseAgentSkillManifest("sample-skill", content.replace("\n", "\r\n").encodeToByteArray())

        assertEquals("sample-skill", manifest.name)
        assertEquals("Find examples offline.", manifest.description)
        assertEquals("# Instructions\nRead references/example.md.", manifest.instructions)
    }

    @Test
    fun `rejects duplicate names aliases object tags and directory mismatch`() {
        listOf(
            "name: sample-skill\nname: sample-skill\ndescription: Example",
            "name: sample-skill\ndescription: Example\nmetadata: &a {author: example}\nother: *a",
            "name: sample-skill\ndescription: !!java.lang.String Example",
            "name: another-skill\ndescription: Example",
            "name: sample-skill\ndescription: ' '",
        ).forEach { fields ->
            assertFailsWith<IllegalArgumentException>(fields) {
                parseAgentSkillManifest("sample-skill", "---\n$fields\n---\nInstructions".encodeToByteArray())
            }
        }
    }

    @Test
    fun `rejects invalid UTF-8 and data beyond the manifest limit`() {
        assertFailsWith<IllegalArgumentException> { parseAgentSkillManifest("sample", byteArrayOf(0xc3.toByte(), 0x28)) }
        assertFailsWith<IllegalArgumentException> { parseAgentSkillManifest("sample", ByteArray(256 * 1024 + 1)) }
    }
}
