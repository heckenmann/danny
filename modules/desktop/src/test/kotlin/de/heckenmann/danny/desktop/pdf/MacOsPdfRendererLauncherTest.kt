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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Checks the macOS worker command and Seatbelt profile without requiring macOS. */
class MacOsPdfRendererLauncherTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun `command launches only the worker with fixed staged inputs`() {
        val root = temporary.root.toPath()
        val javaHome = Files.createDirectory(root.resolve("runtime"))
        val java = Files.createFile(javaHome.resolve("java"))
        val bundle = createBundle(root)
        val snapshot = Files.createFile(root.resolve("selected document.pdf"))
        val profile = Files.createFile(root.resolve("renderer.sb"))
        val workerTemp = Files.createDirectory(root.resolve("worker temp"))

        val command = MacOsPdfRendererLauncher(javaHome, bundle).command(snapshot, profile, workerTemp, java)

        assertEquals(listOf("/usr/bin/sandbox-exec", "-f", profile.toString(), "--"), command.take(4))
        assertTrue("-Xshare:off" in command.takeWhile { it != "-cp" })
        assertEquals(PdfiumWorker::class.java.name, command[command.lastIndex - 2])
        assertEquals(bundle.resolve("lib/libpdfium.dylib").toRealPath().toString(), command[command.lastIndex - 1])
        assertEquals(snapshot.toRealPath().toString(), command.last())
    }

    @Test
    fun `worker gets only a private home without inheriting the callers environment`() {
        val root = temporary.root.toPath()
        val workerTemp = Files.createDirectory(root.resolve("worker temp"))
        val environment = mutableMapOf("HOME" to "/outside-sandbox", "DUMMY_TOKEN" to "fixture")

        MacOsPdfRendererLauncher(root, root).configureWorkerEnvironment(environment, workerTemp)

        assertEquals(mapOf("HOME" to workerTemp.toRealPath().toString()), environment)
    }

    @Test
    fun `profile denies by default and confines writes to worker temp`() {
        val root = temporary.root.toPath()
        val javaHome = Files.createDirectory(root.resolve("runtime"))
        val java = Files.createFile(javaHome.resolve("java"))
        val bundle = createBundle(root)
        val snapshot = Files.createFile(root.resolve("selected.pdf"))
        val workerTemp = Files.createDirectory(root.resolve("worker-temp"))
        val unrelated = Files.createFile(root.resolve("secret.txt"))

        val profile = MacOsPdfRendererLauncher(javaHome, bundle).profile(snapshot, workerTemp, java, emptyList())

        assertTrue("(deny default)" in profile)
        assertFalse("(allow file-read-metadata \"" in profile)
        assertTrue("(allow file-read-metadata (literal " in profile)
        assertTrue("(allow file-map-executable (subpath " in profile)
        assertTrue("(import \"dyld-support.sb\")" in profile)
        assertTrue("(subpath \"${workerTemp.toRealPath()}\")" in profile)
        assertFalse("${unrelated.toRealPath()}\"" in profile)
        assertFalse("mach-lookup" in profile)
        assertFalse("network" in profile)
    }

    private fun createBundle(root: Path): Path {
        val bundle = Files.createDirectory(root.resolve("pdf-renderer"))
        Files.createDirectory(bundle.resolve("lib"))
        Files.createFile(bundle.resolve("lib/libpdfium.dylib"))
        Files.createFile(bundle.resolve("danny-pdf-renderer.jar"))
        Files.createFile(bundle.resolve("kotlin-stdlib.jar"))
        return bundle
    }
}
