/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.skills

import de.heckenmann.danny.protocol.LocalSkillBundleLimits
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class LocalSkillFolderReaderTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `captures assets and empty directories without executing scripts`() {
        val folder = sampleFolder()
        val script = "touch unexpected".encodeToByteArray()
        Files.createDirectory(folder.resolve("assets"))
        Files.createDirectory(folder.resolve("scripts"))
        Files.write(folder.resolve("scripts/setup.sh"), script)

        val bundle = readLocalSkillFolder(folder)

        assertEquals("sample-skill", bundle.directoryName)
        assertEquals(listOf("SKILL.md", "assets", "scripts", "scripts/setup.sh"), bundle.entries.map { it.path })
        assertNull(bundle.entries.first { it.path == "assets" }.bytes)
        assertContentEquals(script, bundle.entries.first { it.path == "scripts/setup.sh" }.bytes)
        assertFalse(Files.exists(folder.resolve("unexpected")))
    }

    @Test
    fun `does not follow links to a folder or file`() {
        val folder = sampleFolder()
        val linkedFolder = root.resolve("linked-folder")
        assumeTrue(runCatching { Files.createSymbolicLink(linkedFolder, folder) }.isSuccess)
        assertFailsWith<IllegalArgumentException> { readLocalSkillFolder(linkedFolder) }
        val otherFile = Files.writeString(root.resolve("external-file"), "unrelated")
        Files.createSymbolicLink(folder.resolve("linked-file"), otherFile)
        assertFailsWith<IllegalArgumentException> { readLocalSkillFolder(folder) }
    }

    @Test
    fun `rejects files and folders beyond the import limits`() {
        val folder = sampleFolder()
        val large = folder.resolve("too-large")
        RandomAccessFile(large.toFile(), "rw").use { it.setLength(LocalSkillBundleLimits.MAX_FILE_BYTES + 1L) }
        assertFailsWith<IllegalArgumentException> { readLocalSkillFolder(folder) }
        Files.delete(large)
        repeat(LocalSkillBundleLimits.MAX_ENTRIES) { Files.createDirectory(folder.resolve("folder-$it")) }
        assertFailsWith<IllegalArgumentException> { readLocalSkillFolder(folder) }
    }

    @Test
    fun `rejects cumulative bytes and excessive nesting`() {
        val folder = sampleFolder()
        val files =
            List(4) { index ->
                folder.resolve("part-$index").also { part ->
                    RandomAccessFile(part.toFile(), "rw").use { it.setLength(LocalSkillBundleLimits.MAX_FILE_BYTES.toLong()) }
                }
            }
        assertFailsWith<IllegalArgumentException> { readLocalSkillFolder(folder) }
        files.forEach(Files::delete)
        var current = folder
        repeat(LocalSkillBundleLimits.MAX_PATH_DEPTH + 1) { current = Files.createDirectory(current.resolve("deep")) }
        assertFailsWith<IllegalArgumentException> { readLocalSkillFolder(folder) }
    }

    @Test
    fun `requires a root manifest`() {
        assertFailsWith<IllegalArgumentException> { readLocalSkillFolder(root) }
    }

    private fun sampleFolder(): Path =
        Files.createDirectory(root.resolve("sample-skill")).also { Files.writeString(it.resolve("SKILL.md"), "sample") }
}
