/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** Opens one PDF in a Linux process with no network or workspace access beyond its staged snapshot. */
internal class LinuxPdfRendererLauncher(
    private val javaHome: Path,
    private val bundle: Path,
) : PdfWorkerLauncher {
    /** Starts the restricted renderer only; cannot fall back to a normal JVM. */
    override fun start(snapshot: Path): Process {
        check(rendererSandboxAvailable(System.getProperty("os.name"))) {
            "An isolated PDF renderer is unavailable on this system"
        }
        check(Files.isExecutable(javaHome.resolve("bin/java"))) { "The PDF renderer JVM is unavailable" }
        return ProcessBuilder(command(snapshot))
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .also { it.environment().clear() }
            .start()
    }

    /** Resolves the installed runtime and returns a fixed argument vector with explicit read-only mounts. */
    internal fun command(snapshot: Path): List<String> {
        val installed =
            listOf(
                bundle.resolve("danny-pdf-renderer.jar") to "/worker/renderer.jar",
                bundle.resolve("kotlin-stdlib.jar") to "/worker/kotlin.jar",
                bundle.resolve("lib/libpdfium.so") to "/worker/libpdfium.so",
                snapshot to "/input/document.pdf",
            )
        require(installed.all { (file, _) -> Files.isRegularFile(file, NOFOLLOW_LINKS) }) {
            "The PDF renderer bundle or staged document is unavailable"
        }
        return buildList {
            addAll(ISOLATION_ARGUMENTS)
            for (libraryDirectory in SYSTEM_LIBRARIES) {
                val path = Path.of(libraryDirectory)
                if (Files.isDirectory(path)) addAll(listOf("--ro-bind", path.toRealPath().toString(), libraryDirectory))
            }
            addAll(listOf("--ro-bind", javaHome.toRealPath().toString(), "/java"))
            for ((file, destination) in installed) {
                addAll(listOf("--ro-bind", file.toRealPath().toString(), destination))
            }
            addAll(
                listOf(
                    "--chdir",
                    "/tmp",
                    "--",
                    "/java/bin/java",
                    "-Xmx64m",
                    "-XX:-UsePerfData",
                    "--enable-native-access=ALL-UNNAMED",
                    "-cp",
                    "/worker/renderer.jar:/worker/kotlin.jar",
                    PdfiumWorker::class.java.name,
                    "/worker/libpdfium.so",
                    "/input/document.pdf",
                ),
            )
        }
    }

    private companion object {
        /** Fixed namespace, process and filesystem restrictions before any files are mounted. */
        val ISOLATION_ARGUMENTS =
            listOf(
                BUBBLEWRAP.toString(),
                "--unshare-all",
                "--unshare-user",
                "--disable-userns",
                "--die-with-parent",
                "--new-session",
                "--cap-drop",
                "ALL",
                "--clearenv",
                "--dir",
                "/worker",
                "--dir",
                "/input",
                "--dev",
                "/dev",
                "--proc",
                "/proc",
                "--tmpfs",
                "/tmp",
            )

        val SYSTEM_LIBRARIES = listOf("/lib", "/lib64", "/usr/lib", "/usr/lib64")
    }
}

private val BUBBLEWRAP = Path.of("/usr/bin/bwrap")

/** Checks the fixed Linux sandbox executable without launching a worker or opening a document. */
internal fun rendererSandboxAvailable(osName: String): Boolean = osName.equals("Linux", ignoreCase = true) && Files.isExecutable(BUBBLEWRAP)
