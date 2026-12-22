/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.protocol.DirectoryGrantOrigin
import de.heckenmann.danny.protocol.FileContentRead
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

internal class GrantedDirectoryTextSearchTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `finds late matches in large files with bounded memory`() {
        val file = root.resolve("large.txt")
        Files.newBufferedWriter(file).use { writer ->
            val block = "x".repeat(8192)
            repeat(6000) { writer.write(block) }
            writer.write("ENERGIE\r\nnext Energie\rlast")
        }
        val matches = search("energie")
        assertEquals(listOf(1, 2), matches.map { it.first })
        assertEquals(240, matches.first().second.length)
        assertEquals("next Energie", matches.last().second)
        val local = LocalClientDirectoryFileAccess(root.toRealPath(), DirectoryAccessMode.READ_ONLY)
        assertEquals(matches, local.search("energie", "").map { it.line to it.snippet })
        val grant =
            DirectoryGrant(
                "id",
                "shared",
                root.toString(),
                DirectoryGrantOrigin.SERVER,
                DirectoryAccessMode.READ_ONLY,
                null,
                Instant.EPOCH,
                Instant.EPOCH,
            )
        val server =
            DirectoryGrantServerReadOperations({ _, path, _ -> root.resolve(path) }, { _, target -> root.relativize(target).toString() })
        assertEquals(matches, server.search(grant, grant.id, "energie", "").map { it.line to it.snippet })
    }

    @Test
    fun `preserves block boundary matches and CRLF line numbers`() {
        Files.writeString(root.resolve("boundary.txt"), "a".repeat(8189) + "Ölkanne\r\n" + "b".repeat(8185) + "\r\nölkanne")
        assertEquals(listOf(1, 3), search("ölkanne").map { it.first })
        assertEquals(emptyList<Pair<Int, String>>(), search("kanne\r\n"))
    }

    @Test
    fun `bounds result count and ignores malformed input`() {
        Files.write(root.resolve("invalid.bin"), byteArrayOf(0x67, 0x6f, 0x0a, 0xff.toByte()))
        assertEquals(emptyList<Pair<Int, String>>(), search("go"))
        Files.writeString(root.resolve("valid.txt"), "go\n".repeat(300))
        assertEquals((1..200).toList(), search("go").map { it.first })
    }

    @Test
    fun `withholds buffered matches when the final source check fails`() {
        Files.writeString(root.resolve("revoked.txt"), "match\n")
        assertThrows(IllegalStateException::class.java) {
            searchGrantedDirectoryText(
                root,
                "match",
                open = { file ->
                    val original = LocalFileRangeSource { file }.openFileRead()
                    object : FileContentRead by original {
                        override fun readRange(
                            offset: Long,
                            maximumBytes: Int,
                        ): ByteArray {
                            check(offset < sizeBytes) { "Grant was revoked" }
                            return original.readRange(offset, maximumBytes)
                        }
                    }
                },
                match = { _, _, _: String -> error("Must not publish stale matches") },
            )
        }.also { assertEquals("Grant was revoked", it.message) }
    }

    private fun search(query: String): List<Pair<Int, String>> =
        searchGrantedDirectoryText(
            root,
            query,
            open = { file -> LocalFileRangeSource { file }.openFileRead() },
            match = { _, line, snippet -> line to snippet },
        )
}
