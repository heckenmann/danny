/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Runs a trusted test-only entry point with the production worker mount and namespace options. */
class PdfSandboxIsolationSmokeTest {
    @Test
    @EnabledIfEnvironmentVariable(named = "DANNY_TEST_PDF_ATTACHMENT_SANDBOX", matches = "true")
    fun `worker mounts hide the host sibling and keep input and networking isolated`(
        @TempDir root: Path,
    ) {
        val snapshot = Files.writeString(root.resolve("document.pdf"), "pdf sandbox fixture")
        val sibling = Files.writeString(root.resolve("synthetic-sibling.txt"), "not mounted")
        val probe = writeProbeJar(root.resolve("probe.jar"))
        val javaHome = Path.of(System.getProperty("java.home"))
        val hostNetwork = Files.readSymbolicLink(Path.of("/proc/self/ns/net")).toString()
        val command = LinuxPdfAttachmentSandbox(javaHome, listOf(probe)).command(snapshot)
        // Keep the production namespace, mounts and JVM flags; substitute only the trusted test entry point.
        val productionTail = listOf(PdfAttachmentWorker::class.java.name, "/input/document.pdf")
        assertEquals(productionTail, command.takeLast(productionTail.size))
        val probeCommand =
            command.dropLast(productionTail.size) + listOf(PdfSandboxIsolationProbe::class.java.name, sibling.toString(), hostNetwork)
        val process =
            ProcessBuilder(probeCommand)
                .inheritIO()
                .also { it.environment().clear() }
                .start()
        try {
            assertTrue(process.waitFor(15, TimeUnit.SECONDS), "Isolation probe timed out")
            assertEquals(0, process.exitValue(), "Isolation probe failed")
            assertEquals("pdf sandbox fixture", Files.readString(snapshot))
        } finally {
            if (process.isAlive) process.destroyForcibly().waitFor(5, TimeUnit.SECONDS)
        }
    }

    private fun writeProbeJar(destination: Path): Path {
        val entry = PdfSandboxIsolationProbe::class.java.name.replace('.', '/') + ".class"
        JarOutputStream(Files.newOutputStream(destination)).use { jar ->
            jar.putNextEntry(JarEntry(entry))
            checkNotNull(PdfSandboxIsolationProbe::class.java.getResourceAsStream("/$entry")).use { it.copyTo(jar) }
            jar.closeEntry()
        }
        return destination
    }
}
