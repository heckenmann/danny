/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.canvas.CanvasTool
import de.heckenmann.danny.workspace.FakeWorkspaceFileStore
import de.heckenmann.danny.workspace.WorkspaceFileService
import io.mockk.mockk
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Verifies that tool-driven SVG imports enforce the workspace read budget. */
class CanvasSvgToolTest {
    @Test
    fun `importSvg creates a complete drawing through one canvas action`() {
        val canvas = FakeCanvasOperations()
        val tool = CanvasTool(CanvasToolPortAdapter(canvas, FakeConversationStore(), mockk<WorkspaceFileService>(relaxed = true)))

        val result = tool.execute("""{"action":"importSvg","svg":"<svg viewBox=\"0 0 20 20\"><rect width=\"10\" height=\"8\"/></svg>"}""")

        assertTrue(result.success)
        assertEquals(listOf("importFigures:1"), canvas.actions)
        assertEquals("rect", canvas.lastFigure.type)
    }

    @Test
    fun `workspace SVG import rejects large inputs before hashing`(
        @TempDir temp: Path,
    ) {
        val workspace = WorkspaceFileService(FakeWorkspaceFileStore(), temp.resolve("db/danny").toString())
        val canvas = FakeCanvasOperations()
        val tool = CanvasTool(CanvasToolPortAdapter(canvas, FakeConversationStore(), workspace))
        val root = workspace.workspaceRoot()
        Files.writeString(root.resolve("direct.svg"), """<svg viewBox="0 0 20 20"><rect width="10" height="8"/></svg>""")
        // A sparse file exercises the gate without allocating the logical size.
        RandomAccessFile(root.resolve("large.svg").toFile(), "rw").use { it.setLength(Int.MAX_VALUE.toLong() + 1) }

        assertTrue(tool.execute("""{"action":"importSvg","path":"direct.svg"}""").success)
        val rejected = tool.execute("""{"action":"importSvg","path":"large.svg"}""")
        assertFalse(rejected.success)
        assertTrue(rejected.error.orEmpty().contains("1 MiB"))
        assertNull(workspace.requireFileWithoutContent(null, "large.svg").sha256)
        assertEquals(listOf("importFigures:1"), canvas.actions)
    }
}
