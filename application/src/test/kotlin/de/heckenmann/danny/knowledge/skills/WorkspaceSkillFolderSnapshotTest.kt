/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class WorkspaceSkillFolderSnapshotTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun `reads workspace relative bundles with bytes and empty directories intact`() {
        val workspace = Files.createDirectory(temp.resolve("workspace"))
        val source = Files.createDirectories(workspace.resolve("staging/sample"))
        writeManifest(source)
        Files.createDirectory(source.resolve("references"))
        Files.createDirectory(source.resolve("assets"))
        val resource = byteArrayOf(0, 9, -1)
        Files.write(source.resolve("assets/data"), resource)
        val result = readWorkspaceSkillFolder(workspace, "staging/sample") { false }
        assertEquals("sample", result.manifest.name)
        assertEquals(null, result.entries.single { it.path == "references" }.bytes)
        assertArrayEquals(resource, result.entries.single { it.path == "assets/data" }.bytes)
    }

    @Test
    fun `denies absolute traversal and reserved sources`() {
        val workspace = Files.createDirectory(temp.resolve("workspace"))
        val outside = Files.createDirectory(temp.resolve("sample"))
        writeManifest(outside)
        Files.createDirectories(workspace.resolve("skills/.revisions/sample"))
        for (path in listOf(outside.toString(), "../sample", "skills", "skills/.revisions/sample")) {
            assertThrows(IllegalArgumentException::class.java) { readWorkspaceSkillFolder(workspace, path) { false } }
        }
    }

    @Test
    fun `rejects source aliases and linked bundle entries`() {
        val workspace = Files.createDirectory(temp.resolve("workspace"))
        val outside = Files.createDirectory(temp.resolve("sample"))
        writeManifest(outside)
        val alias = runCatching { Files.createSymbolicLink(workspace.resolve("sample"), outside) }
        assumeTrue(alias.isSuccess, "Symbolic links are not available in this test environment")
        assertThrows(IllegalArgumentException::class.java) { readWorkspaceSkillFolder(workspace, "sample") { false } }
        val real = Files.createDirectories(workspace.resolve("staging/sample"))
        writeManifest(real)
        Files.createSymbolicLink(real.resolve("outside.md"), outside.resolve("SKILL.md"))
        assertThrows(IllegalArgumentException::class.java) { readWorkspaceSkillFolder(workspace, "staging/sample") { false } }
    }

    @Test
    fun `cancellation stops before walking the source`() {
        val workspace = Files.createDirectory(temp.resolve("workspace"))
        val source = Files.createDirectory(workspace.resolve("sample"))
        writeManifest(source)
        assertThrows(InterruptedException::class.java) { readWorkspaceSkillFolder(workspace, "sample") { true } }
    }

    private fun writeManifest(source: Path) {
        Files.writeString(source.resolve("SKILL.md"), "---\nname: sample\ndescription: A sample skill\n---\n\nInstructions.\n")
    }
}
