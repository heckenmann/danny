/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/**
 * Starts a disposable Linux PDF parser with a read-only runtime and one read-only input.
 * The application supplies trusted installed JVM and worker artifacts, never a caller command or classpath.
 */
internal class LinuxPdfAttachmentSandbox(
    private val javaHome: Path,
    private val workerJars: List<Path>,
) {
    /** Starts only the restricted command; there is no unsandboxed fallback. */
    fun launch(snapshot: Path): Process {
        check(isAvailable()) {
            "An isolated PDF attachment worker is unavailable on this system"
        }
        check(Files.isExecutable(javaHome.resolve("bin/java"))) { "The attachment worker JVM is unavailable" }
        return ProcessBuilder(command(snapshot))
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .also { it.environment().clear() }
            .start()
    }

    /** Exact argument vector with explicit mounts, available for inspection without starting a worker. */
    internal fun command(snapshot: Path): List<String> {
        require(Files.isRegularFile(snapshot, NOFOLLOW_LINKS)) { "Invalid staged PDF input" }
        require(workerJars.isNotEmpty() && workerJars.all { Files.isRegularFile(it, NOFOLLOW_LINKS) }) {
            "Invalid PDF attachment worker runtime"
        }
        val classpath = workerJars.indices.joinToString(":") { "/worker/$it.jar" }
        return buildList {
            addAll(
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
                    "/input",
                    "--dir",
                    "/worker",
                    "--dev",
                    "/dev",
                    "--proc",
                    "/proc",
                    "--tmpfs",
                    "/tmp",
                ),
            )
            for (libraryDirectory in SYSTEM_LIBRARIES) {
                val path = Path.of(libraryDirectory)
                if (Files.isDirectory(path)) addAll(listOf("--ro-bind", path.toRealPath().toString(), libraryDirectory))
            }
            addAll(listOf("--ro-bind", javaHome.toRealPath().toString(), "/java"))
            workerJars.forEachIndexed { index, jar -> addAll(listOf("--ro-bind", jar.toRealPath().toString(), "/worker/$index.jar")) }
            addAll(listOf("--ro-bind", snapshot.toRealPath().toString(), "/input/document.pdf"))
            addAll(
                listOf(
                    "--chdir",
                    "/tmp",
                    "--",
                    "/java/bin/java",
                    "-Xmx96m",
                    "-XX:-UsePerfData",
                    "-cp",
                    classpath,
                    PdfAttachmentWorker::class.java.name,
                    "/input/document.pdf",
                ),
            )
        }
    }

    companion object {
        /** Uses only the distribution sandbox executable on Linux. */
        fun isAvailable(): Boolean = System.getProperty("os.name").equals("Linux", ignoreCase = true) && Files.isExecutable(BUBBLEWRAP)

        private val BUBBLEWRAP = Path.of("/usr/bin/bwrap")
        private val SYSTEM_LIBRARIES = listOf("/lib", "/lib64", "/usr/lib", "/usr/lib64")
    }
}
