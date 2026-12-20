/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import de.heckenmann.danny.protocol.LocalSkillBundleLimits
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class LocalSkillBundleTransferTest {
    @Test
    fun `retains exact bytes from successive chunks and distinguishes empty files from directories`() {
        val transfer = withManifest()
        transfer.startEntry("empty-directory", null)
        transfer.startEntry("empty-file", 0)
        transfer.startEntry("references/note", 4)
        transfer.append(byteArrayOf(1, 2))
        transfer.append(byteArrayOf(3, 4))
        val bundle = transfer.finish()

        assertEquals("sample", bundle.manifest.name)
        assertNull(bundle.entries.first { it.path == "empty-directory" }.bytes)
        assertContentEquals(ByteArray(0), bundle.entries.first { it.path == "empty-file" }.bytes)
        assertContentEquals(byteArrayOf(1, 2, 3, 4), bundle.entries.first { it.path == "references/note" }.bytes)
        assertFailsWith<IllegalStateException> { transfer.finish() }
    }

    @Test
    fun `rejects chunks out of sequence and incomplete files`() {
        val transfer = withManifest()
        assertFailsWith<IllegalArgumentException> { transfer.append(byteArrayOf(1)) }
        transfer.startEntry("note", 2)
        assertFailsWith<IllegalArgumentException> { transfer.startEntry("second-note", 0) }
        assertFailsWith<IllegalArgumentException> { transfer.append(ByteArray(3)) }
        transfer.append(byteArrayOf(1))
        assertFailsWith<IllegalArgumentException> { transfer.finish() }
    }

    @Test
    fun `rejects excessive declared bytes and oversized chunks`() {
        val transfer = withManifest()
        val limit = LocalSkillBundleLimits.MAX_FILE_BYTES
        assertFailsWith<IllegalArgumentException> { transfer.startEntry("too-big", limit + 1) }
        transfer.startEntry("chunked", limit)
        assertFailsWith<IllegalArgumentException> { transfer.append(ByteArray(LocalSkillBundleLimits.MAX_CHUNK_BYTES + 1)) }

        val aggregate = withManifest()
        repeat(3) { file ->
            val chunk = ByteArray(LocalSkillBundleLimits.MAX_CHUNK_BYTES)
            aggregate.startEntry("part-$file", limit)
            repeat(limit / chunk.size) { aggregate.append(chunk) }
        }
        assertFailsWith<IllegalArgumentException> { aggregate.startEntry("fourth-part", limit) }
    }

    @Test
    fun `rejects repeated unsafe and excess entries`() {
        val transfer = withManifest()
        assertFailsWith<IllegalArgumentException> { transfer.startEntry("SKILL.md", 0) }
        assertFailsWith<IllegalArgumentException> { transfer.startEntry("../outside", null) }
        repeat(LocalSkillBundleLimits.MAX_ENTRIES - 1) { transfer.startEntry("folder-$it", null) }
        assertFailsWith<IllegalArgumentException> { transfer.startEntry("one-too-many", null) }
    }

    private fun withManifest(): LocalSkillBundleTransfer {
        val manifest = "---\nname: sample\ndescription: Stream test\n---\nInstructions".encodeToByteArray()
        return LocalSkillBundleTransfer("sample").also { transfer ->
            transfer.startEntry("SKILL.md", manifest.size)
            transfer.append(manifest)
        }
    }
}
