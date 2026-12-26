/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import de.heckenmann.danny.protocol.PdfPageSize
import de.heckenmann.danny.protocol.PdfTileRequest
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.FileVisitOption.FOLLOW_LINKS
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/** Positive packaged-path smoke for supported Linux, macOS, and Windows application images. */
class PdfRendererSandboxSmokeTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @get:Rule
    val installation =
        TemporaryFolder(
            System
                .getenv("ProgramFiles")
                ?.takeIf {
                    System.getenv("DANNY_TEST_PDF_RENDERER_SANDBOX") == "true" && System.getenv("RUNNER_OS") == "Windows"
                }?.let { Path.of(it).toFile() },
        )

    @Test
    fun `packaged renderer reads and paints an actual PDF in the platform sandbox`() {
        assumeTrue(System.getenv("DANNY_TEST_PDF_RENDERER_SANDBOX") == "true")
        val builtImage = Path.of(checkNotNull(System.getProperty("danny.test.pdfApplicationImage")))
        // Exercise the same inherited filesystem permissions as a machine-wide Windows installation.
        val imageRoot =
            if (System.getenv("RUNNER_OS") == "Windows") {
                val target = installation.newFolder("Danny PDF smoke")
                check(builtImage.toFile().copyRecursively(target))
                target.toPath()
            } else {
                builtImage
            }
        val resources = findPath(imageRoot, "platform PDF renderer bundle") { path -> path.fileName.toString() == "pdf-renderer" }
        println("Packaged PDF smoke located the renderer bundle.")
        val bundle = checkNotNull(installedRendererBundle(resources.parent))
        val javaName = if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) "java.exe" else "java"
        val java = findPath(imageRoot, "packaged Java launcher") { path -> path.fileName.toString() == javaName }
        println("Packaged PDF smoke located the Java launcher.")
        val javaHome = java.parent.parent
        val input = temporary.root.toPath().resolve("sample.pdf")
        Files.writeString(input, redPagePdf(), Charsets.US_ASCII)
        val osName = System.getProperty("os.name")
        val errorFile = temporary.newFile("worker-stderr.txt")
        val launcher =
            when {
                osName.startsWith("Linux", ignoreCase = true) -> LinuxPdfRendererLauncher(javaHome, bundle)
                osName.startsWith("Windows", ignoreCase = true) -> WindowsPdfRendererLauncher(javaHome, bundle, errorFile.toPath())
                else -> MacOsPdfRendererLauncher(javaHome, bundle, ProcessBuilder.Redirect.INHERIT)
            }

        var worker: Process? = null
        try {
            assertEquals(listOf(PdfPageSize(72f, 72f)), PdfWorkerTransport.metadata(launcher.start(input).also { worker = it }, 12_000))
            val request = PdfTileRequest(0, 4, 4, 10, 10, 72, 72)
            val pixels = PdfWorkerTransport.render(launcher.start(input).also { worker = it }, request, 12_000)
            assertEquals(request.byteCount, pixels.size)
            // The entire page is painted red. PDFium returns the color as B, G, R, unused.
            for (offset in pixels.indices step 4) {
                assertContentEquals(byteArrayOf(0, 0, -1), pixels.copyOfRange(offset, offset + 3))
            }
        } catch (failure: Throwable) {
            reportMacJvmStartup(osName, javaHome, bundle, input, failure)
            throw failure
        } finally {
            worker?.takeUnless { it.isAlive }?.let { println("Last PDF worker exit code: ${it.exitValue()}") }
            launcher.close(input)
            if (errorFile.length() > 0) println(errorFile.inputStream().use { it.readNBytes(4096).decodeToString() })
        }
    }

    private fun reportMacJvmStartup(
        osName: String,
        javaHome: Path,
        bundle: Path,
        snapshot: Path,
        failure: Throwable,
    ) {
        if (!osName.startsWith("Mac", ignoreCase = true)) return
        try {
            diagnoseMacJvmStartup(javaHome, bundle, snapshot)
        } catch (diagnosticFailure: Exception) {
            failure.addSuppressed(diagnosticFailure)
            if (diagnosticFailure is InterruptedException) Thread.currentThread().interrupt()
        }
    }

    /** Separates final-image JVM startup from the sandboxed PDFium transaction using only Java's version command. */
    private fun diagnoseMacJvmStartup(
        javaHome: Path,
        bundle: Path,
        snapshot: Path,
    ) {
        val folder = temporary.newFolder("mac-jvm-startup").toPath()
        val workerTemp = Files.createDirectory(folder.resolve("tmp"))
        val profile = folder.resolve("renderer.sb")
        val java = javaHome.resolve("bin/java").toRealPath()
        val launcher = MacOsPdfRendererLauncher(javaHome, bundle)
        Files.writeString(profile, launcher.profile(snapshot, workerTemp, java))
        // Keep the worker's JVM flags; omit its classpath, main class, and all document arguments.
        val sandboxed = launcher.command(snapshot, profile, workerTemp, java).takeWhile { it != "-cp" } + "-version"
        val javaIndex = sandboxed.indexOf(java.toString())
        check(javaIndex >= 0)
        logJvmStartup("unrestricted", sandboxed.drop(javaIndex), workerTemp, launcher)
        logJvmStartup("under Seatbelt", sandboxed, workerTemp, launcher)
    }

    private fun logJvmStartup(
        label: String,
        command: List<String>,
        workerTemp: Path,
        launcher: MacOsPdfRendererLauncher,
    ) {
        val process =
            ProcessBuilder(command)
                .directory(workerTemp.toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .also { launcher.configureWorkerEnvironment(it.environment(), workerTemp) }
                .start()
        try {
            if (process.waitFor(5, TimeUnit.SECONDS)) {
                println("Packaged Java -version ($label) exited with ${process.exitValue()}.")
            } else {
                println("Packaged Java -version ($label) timed out.")
            }
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    private fun findPath(
        root: Path,
        description: String,
        matches: (Path) -> Boolean,
    ): Path =
        Files.walk(root, FOLLOW_LINKS).use { paths ->
            paths
                .filter(
                    matches,
                ).findFirst()
                .orElseThrow { AssertionError("The $description is missing from the application image at $root") }
        }

    /** Keeps the package smoke independent from any other parser, document, or external test input. */
    private fun redPagePdf(): String {
        val content = "1 0 0 rg\n0 0 72 72 re f\n"
        val objects =
            listOf(
                "<< /Type /Catalog /Pages 2 0 R >>",
                "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 72 72] /Resources << >> /Contents 4 0 R >>",
                "<< /Length ${content.length} >>\nstream\n${content}endstream",
            )
        return buildString {
            append("%PDF-1.4\n")
            val offsets =
                objects.mapIndexed { index, value ->
                    length.also { append("${index + 1} 0 obj\n$value\nendobj\n") }
                }
            val xref = length
            append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
            offsets.forEach { append("${it.toString().padStart(10, '0')} 00000 n \n") }
            append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        }
    }
}
