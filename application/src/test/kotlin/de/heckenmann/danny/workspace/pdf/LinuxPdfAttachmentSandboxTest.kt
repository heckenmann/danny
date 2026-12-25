/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Checks the Linux worker boundary without requiring namespace support in the test host. */
class LinuxPdfAttachmentSandboxTest {
    @Test
    fun `command binds only the selected input and installed parser artifacts`(
        @TempDir root: Path,
    ) {
        val javaHome = Files.createDirectory(root.resolve("runtime"))
        val jar = Files.createFile(root.resolve("worker.jar"))
        val snapshot = Files.createFile(root.resolve("staged input.pdf"))
        val sibling = Files.createFile(root.resolve("private sibling.pdf"))
        val command = LinuxPdfAttachmentSandbox(javaHome, listOf(jar)).command(snapshot)

        assertTrue(listOf("--unshare-all", "--unshare-user", "--disable-userns", "--clearenv", "--die-with-parent").all(command::contains))
        assertFalse(command.contains("--bind"))
        assertFalse(command.contains("--share-net"))
        assertFalse(command.contains(sibling.toString()))
        assertFalse(command.contains(root.toString()))
        val input = command.indexOf("/input/document.pdf")
        assertEquals(listOf("--ro-bind", snapshot.toRealPath().toString()), command.subList(input - 2, input))
        val worker = command.indexOf("--")
        assertEquals("/java/bin/java", command[worker + 1])
        assertEquals("/input/document.pdf", command.last())
        assertFalse(command.drop(worker).contains(snapshot.toString()))
    }

    @Test
    fun `missing worker artifacts and directory inputs are rejected`(
        @TempDir root: Path,
    ) {
        val snapshot = Files.createFile(root.resolve("snapshot.pdf"))
        val jar = Files.createFile(root.resolve("worker.jar"))
        assertFailsWith<IllegalArgumentException> { LinuxPdfAttachmentSandbox(root, emptyList()).command(snapshot) }
        assertFailsWith<IllegalArgumentException> { LinuxPdfAttachmentSandbox(root, listOf(jar)).command(root) }
    }
}
