/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.InterruptedIOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorkspaceFilePathsTest {
    @Test
    fun `mutation directory must already exist and only destinations may use the root`(
        @TempDir root: Path,
    ) {
        val canonical = root.toRealPath()
        val folder = canonical.resolve("reports/old").createDirectories()
        Files.writeString(canonical.resolve("notes.txt"), "test")

        assertEquals(canonical, WorkspaceFileDirectories.existing("", canonical, asSource = false))
        assertEquals(folder, WorkspaceFileDirectories.existing("reports/old", canonical, asSource = true))
        assertFailsWith<IllegalArgumentException> { WorkspaceFileDirectories.existing("", canonical, asSource = true) }
        for (invalid in listOf(
            "reports/missing",
            "reports/../reports",
            "/reports",
            "reports//old",
            "reports\\old",
            "C:/reports",
            "notes.txt",
        )) {
            assertFailsWith<IllegalArgumentException> { WorkspaceFileDirectories.existing(invalid, canonical, asSource = false) }
        }
        assertFalse(Files.exists(canonical.resolve("reports/missing")))
    }

    @Test
    fun `mutation directory does not follow links or include private skill revisions`(
        @TempDir root: Path,
    ) {
        val canonical = root.toRealPath()
        val target = canonical.resolve("reports").createDirectories()
        canonical.resolve("skills/.revisions").createDirectories()

        assertFailsWith<IllegalArgumentException> { WorkspaceFileDirectories.existing("skills", canonical, asSource = true) }
        assertFailsWith<IllegalArgumentException> { WorkspaceFileDirectories.existing("skills/.revisions", canonical, asSource = false) }
        assertEquals(canonical.resolve("skills"), WorkspaceFileDirectories.existing("skills", canonical, asSource = false))

        assumeTrue(runCatching { Files.createSymbolicLink(canonical.resolve("alias"), target) }.isSuccess)
        assertFailsWith<IllegalArgumentException> { WorkspaceFileDirectories.existing("alias", canonical, asSource = false) }
    }

    @Test
    fun `read only hashing honors interruption before opening a file`(
        @TempDir root: Path,
    ) {
        val file = Files.writeString(root.resolve("sample.txt"), "abc")
        val expected = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertEquals(expected, WorkspaceFilePaths.sha256(file, cancellable = true))

        Thread.currentThread().interrupt()
        try {
            assertFailsWith<InterruptedIOException> { WorkspaceFilePaths.sha256(root.resolve("absent.txt"), cancellable = true) }
            assertTrue(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun `managed paths persist with slash separators on every platform`(
        @TempDir root: Path,
    ) {
        val canonical = root.toRealPath()
        val directory = canonical.resolve("reports").createDirectories()
        val file = Files.writeString(directory.resolve("example.txt"), "test")
        assertEquals("reports/example.txt", WorkspaceFilePaths.relativePath(file, canonical))
    }

    @Test
    fun `workspace root is canonical before resolving nested paths`(
        @TempDir tempDirectory: Path,
    ) {
        val databasePath = tempDirectory.resolve("data/danny.db")
        databasePath.parent.createDirectories()

        val root = WorkspaceFilePaths.workspaceRoot(databasePath.toString())

        assertEquals(root.toRealPath(), root)
        assertEquals(
            root.resolve("reports/result.md"),
            WorkspaceFilePaths.resolveWorkspacePath("reports/result.md", databasePath.toString()),
        )
    }

    @Test
    fun `rejects normalized and case-variant skill revision paths without blocking ordinary files`(
        @TempDir root: Path,
    ) {
        val canonical = root.toRealPath()
        assertFailsWith<IllegalArgumentException> {
            WorkspaceFilePaths.resolveWorkspacePath(
                "reports/../skills/.revisions/item",
                canonical,
            )
        }
        assertFailsWith<IllegalArgumentException> { WorkspaceFilePaths.resolveWorkspacePath("SKILLS/.REVISIONS/item", canonical) }
        assertEquals(canonical.resolve("skills/note.md"), WorkspaceFilePaths.resolveWorkspacePath("skills/note.md", canonical))
        assertFailsWith<IllegalArgumentException> {
            WorkspaceFilePaths.requireUnmanagedSkillPath(canonical.resolve("skills"), canonical, allowSkillParent = false)
        }
    }

    @Test
    fun `rejects aliases to the managed area even for targets that do not exist yet`(
        @TempDir root: Path,
    ) {
        val canonical = root.toRealPath()
        val managed = canonical.resolve("skills/.revisions").createDirectories()
        assumeTrue(runCatching { Files.createSymbolicLink(canonical.resolve("alias"), managed) }.isSuccess)
        assertFailsWith<IllegalArgumentException> { WorkspaceFilePaths.resolveWorkspacePath("alias/new.md", canonical) }
    }

    @Test
    fun `workspace scans omit private revision trees and keep ordinary skill files`(
        @TempDir root: Path,
    ) {
        val privateRevision = root.resolve("skills/.revisions/bundle-example").createDirectories()
        Files.writeString(privateRevision.resolve("SKILL.md"), "private")
        val publicFile = Files.writeString(root.resolve("skills/note.md"), "public")
        val directories = mutableListOf<Path>()
        val files = mutableListOf<Path>()

        WorkspaceFilePaths.visitUnmanagedEntries(root, directories::add, files::add)

        assertEquals(listOf(root.resolve("skills")), directories)
        assertEquals(listOf(publicFile), files)
    }

    @Test
    fun `generic directory creation rejects reserved paths before writing`(
        @TempDir root: Path,
    ) {
        assertFailsWith<IllegalArgumentException> {
            WorkspaceFileDirectories.ensure(root.resolve("skills/.revisions/item"), root)
        }
        assertEquals(false, Files.exists(root.resolve("skills")))
    }

    @Test
    fun `skill storage initialization refuses an existing linked parent`(
        @TempDir root: Path,
    ) {
        val external = Files.createDirectory(root.resolve("external"))
        assumeTrue(runCatching { Files.createSymbolicLink(root.resolve("skills"), external) }.isSuccess)

        assertFailsWith<IllegalArgumentException> { WorkspaceSkillPaths.ensureRevisions(root) }
        assertEquals(false, Files.exists(external.resolve(".revisions")))
    }
}
