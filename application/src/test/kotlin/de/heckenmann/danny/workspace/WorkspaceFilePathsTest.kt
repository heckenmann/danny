/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class WorkspaceFilePathsTest {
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
}
