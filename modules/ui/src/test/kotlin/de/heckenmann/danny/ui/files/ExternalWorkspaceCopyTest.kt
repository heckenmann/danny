/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceFileRead
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** Covers local staged copies without invoking the operating-system application chooser. */
class ExternalWorkspaceCopyTest {
    @Test
    fun `copy keeps the extension and closes the managed read ticket`() {
        val content = byteArrayOf(21, 54, 72)
        val port = mockk<WorkspaceFilePort>(relaxed = true)
        val file = WorkspaceFile("managed-id", "nested/report.docx", "report.docx", "application/octet-stream", 3, "", "", "")
        every { port.openFileRead("managed-id") } returns WorkspaceFileRead("ticket", 3)
        every { port.readFileRange("ticket", 0, 3) } returns content
        every { port.readFileRange("ticket", 3, 1) } returns byteArrayOf()
        val copy = port.prepareExternalWorkspaceCopy(file) {}
        val directory = copy.file.parent
        copy.use {
            assertEquals("report.docx", it.file.fileName.toString())
            assertContentEquals(content, Files.readAllBytes(it.file))
        }
        assertFalse(Files.exists(directory))
        verify(exactly = 1) { port.closeFileRead("ticket") }
    }

    @Test
    fun `copy derives only the leaf and rejects unsafe local names`() {
        assertEquals("example.pdf", externalWorkspaceLeaf("nested\\example.pdf"))
        for (invalid in listOf("nested/..", "nested/COM1.txt", "nested/NUL.dat", "file.txt:stream", "log.txt ", "folder/")) {
            assertFailsWith<IllegalArgumentException>(invalid) { externalWorkspaceLeaf(invalid) }
        }
    }

    /** Shell launchers must not be treated as documents, even with misleading double suffixes. */
    @Test
    fun `copy refuses desktop shortcuts and executable file types`() {
        for (invalid in listOf(
            "link.desktop",
            "image.png.LNK",
            "report.pdf.exe",
            "script.command",
            "install.AppImage",
            "location.webloc",
        )) {
            assertFailsWith<IllegalArgumentException>(invalid) { externalWorkspaceLeaf(invalid) }
        }
        assertEquals("manual.txt", externalWorkspaceLeaf("nested/install.cmd/manual.txt"))
    }

    /** Failing to read a removed document must not invoke even the chooser. */
    @Test
    fun `a missing workspace document cannot launch an application`() =
        runBlocking {
            val port = mockk<WorkspaceFilePort>()
            val file = WorkspaceFile("managed-id", "report.txt", "report.txt", "text/plain", 1, "", "", "")
            every { port.openFileRead("managed-id") } throws IllegalStateException("File not found")
            assertFailsWith<IllegalStateException> {
                port.openWorkspaceCopy(file, {}) { _, _ -> throw AssertionError("The application chooser must not run.") }
            }
            verify(exactly = 1) { port.openFileRead("managed-id") }
        }

    /** The chosen application may retain its copy, unlike a missing or cancelled handler. */
    @Test
    fun `keeps an opened copy and removes a copy without an associated app`() =
        runBlocking {
            val port = mockk<WorkspaceFilePort>(relaxed = true)
            val file = WorkspaceFile("managed-id", "notes.txt", "notes.txt", "text/plain", 1, "", "", "")
            every { port.openFileRead("managed-id") } returns WorkspaceFileRead("ticket", 1)
            every { port.readFileRange("ticket", 0, 1) } returns byteArrayOf(21)
            every { port.readFileRange("ticket", 1, 1) } returns byteArrayOf()
            for (expected in listOf(WorkspaceExternalOpenResult.OPENED, WorkspaceExternalOpenResult.NO_COMPATIBLE_APPLICATION)) {
                lateinit var received: Path
                assertEquals(
                    expected,
                    port.openWorkspaceCopy(file, {}) { path, _ ->
                        received = path
                        assertContentEquals(byteArrayOf(21), Files.readAllBytes(path))
                        expected
                    },
                )
                if (expected == WorkspaceExternalOpenResult.OPENED) {
                    try {
                        assertContentEquals(byteArrayOf(21), Files.readAllBytes(received))
                    } finally {
                        Files.deleteIfExists(received)
                        Files.deleteIfExists(received.parent)
                    }
                } else {
                    assertFalse(Files.exists(received.parent))
                }
            }
            verify(exactly = 2) { port.closeFileRead("ticket") }
        }
}
