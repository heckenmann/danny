/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.WorkspaceFile
import org.junit.Test
import kotlin.test.assertEquals

/** Verifies that workspace metadata stays useful when discovery has not checked file content. */
class WorkspaceFileMetadataPresentationTest {
    @Test
    fun `unknown file types remain visible in category filters`() {
        val unknown = WorkspaceFile("f1", "data/notes.txt", "notes.txt", "application/octet-stream", 12, null, "now", "now")
        assertEquals(listOf(unknown), filterWorkspaceFiles(listOf(unknown), "", CANVAS_FILE_TYPE))
        assertEquals(listOf(unknown), filterWorkspaceFiles(listOf(unknown), "", OTHER_FILE_TYPE))
        assertEquals(true, unknown.toClipboardMetadata().contains("sha256=not calculated"))
    }

    @Test
    fun `metadata copy format retains the complete sha256`() {
        val file =
            WorkspaceFile(
                "f1",
                "data/notes.txt",
                "notes.txt",
                "text/plain",
                12,
                "a".repeat(64),
                "now",
                "now",
            )

        assertEquals(
            "path=data/notes.txt\nmimeType=text/plain\nsizeBytes=12\nsha256=${"a".repeat(64)}",
            file.toClipboardMetadata(),
        )
    }
}
