/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Checks the Linux argument contract without relying on host sandbox capabilities. */
class LinuxPdfRendererLauncherTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val temp: Path get() = temporary.root.toPath()

    @Test
    fun `command mounts just the runtime and selected snapshot`() {
        val javaHome = Files.createDirectory(temp.resolve("java"))
        val bundle = createBundle()
        val snapshot = Files.createFile(temp.resolve("selected document.pdf"))
        val unrelated = Files.createFile(temp.resolve("unrelated.pdf"))

        val command = LinuxPdfRendererLauncher(javaHome, bundle).command(snapshot)

        assertEquals("/usr/bin/bwrap", command.first())
        assertTrue(listOf("--unshare-all", "--disable-userns", "--clearenv", "--cap-drop").all { it in command })
        assertFalse("--bind" in command)
        assertFalse(unrelated.toRealPath().toString() in command)
        assertFalse(bundle.toRealPath().toString() in command)
        // The snapshot is one argument even when its host filename contains spaces.
        val mount = command.indexOf(snapshot.toRealPath().toString())
        assertEquals(listOf("--ro-bind", snapshot.toRealPath().toString(), "/input/document.pdf"), command.subList(mount - 1, mount + 2))
        assertEquals(listOf(PdfiumWorker::class.java.name, "/worker/libpdfium.so", "/input/document.pdf"), command.takeLast(3))
    }

    @Test
    fun `missing bundled engine rejects launch before the process is built`() {
        val javaHome = Files.createDirectory(temp.resolve("java"))
        val bundle = createBundle()
        Files.delete(bundle.resolve("lib/libpdfium.so"))
        val snapshot = Files.createFile(temp.resolve("selected.pdf"))
        // No setting or system library can substitute for this missing trusted engine.
        assertFailsWith<IllegalArgumentException> { LinuxPdfRendererLauncher(javaHome, bundle).command(snapshot) }
    }

    private fun createBundle(): Path {
        val bundle = Files.createDirectory(temp.resolve("pdf-renderer"))
        Files.createDirectory(bundle.resolve("lib"))
        Files.createFile(bundle.resolve("lib/libpdfium.so"))
        Files.createFile(bundle.resolve("danny-pdf-renderer.jar"))
        Files.createFile(bundle.resolve("kotlin-stdlib.jar"))
        return bundle
    }
}
