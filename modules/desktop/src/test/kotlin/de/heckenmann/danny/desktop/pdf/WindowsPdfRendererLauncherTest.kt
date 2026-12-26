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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Checks the Windows worker argument contract without requiring AppContainer APIs. */
class WindowsPdfRendererLauncherTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun `arguments contain only the fixed Java worker and staged paths`() {
        val root = temporary.root.toPath()
        val javaHome = Files.createDirectory(root.resolve("Java Runtime"))
        Files.createDirectory(javaHome.resolve("bin"))
        val bundle = Files.createDirectory(root.resolve("PDF Worker"))
        val workerTemp = Files.createDirectory(root.resolve("worker temp"))
        val snapshot = Files.createFile(workerTemp.resolve("document.pdf"))

        val arguments = WindowsPdfRendererLauncher(javaHome, bundle).arguments(workerTemp, bundle.resolve("bin/pdfium.dll"), snapshot)

        assertEquals("-Djava.io.tmpdir=$workerTemp", arguments[2])
        assertEquals("-Duser.home=$workerTemp", arguments[3])
        assertEquals("-cp", arguments[5])
        assertEquals(
            listOf(bundle.resolve("danny-pdf-renderer.jar").toString(), bundle.resolve("kotlin-stdlib.jar").toString()),
            arguments[6].split(';'),
        )
        assertEquals(PdfiumWorker::class.java.name, arguments[7])
        assertEquals(bundle.resolve("bin/pdfium.dll").toString(), arguments[8])
        assertEquals(snapshot.toString(), arguments[9])
        assertFalse(arguments.any { it.contains("powershell", ignoreCase = true) })
    }

    @Test
    fun `Windows support is selected only for Windows names`() {
        val systemRoot = Files.createDirectory(temporary.root.toPath().resolve("Windows"))
        val system32 = Files.createDirectory(systemRoot.resolve("System32"))
        listOf("kernel32.dll", "userenv.dll", "ole32.dll", "advapi32.dll").forEach { name ->
            Files.createFile(system32.resolve(name))
        }

        assertFalse(windowsRendererSandboxAvailable("Linux"))
        assertFalse(windowsRendererSandboxAvailable("Mac OS X", systemRoot))
        assertTrue(windowsRendererSandboxAvailable("Windows 11", systemRoot))
    }

    @Test
    fun `each staged snapshot receives a distinct safe profile name`() {
        val root = temporary.root.toPath()
        val launcher = WindowsPdfRendererLauncher(root, root)
        val first = root.resolve("first/snapshot.pdf")
        val second = root.resolve("second/snapshot.pdf")

        val firstName = launcher.profileName(first)
        val secondName = launcher.profileName(second)

        assertTrue(firstName.matches(Regex("heckenmann[.]danny[.]pdf[.][0-9a-f]{32}")))
        assertTrue(secondName.matches(Regex("heckenmann[.]danny[.]pdf[.][0-9a-f]{32}")))
        assertFalse(firstName == secondName)
    }
}
