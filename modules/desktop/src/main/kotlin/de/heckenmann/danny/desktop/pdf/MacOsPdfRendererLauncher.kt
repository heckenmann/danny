/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** Starts the PDF renderer under the macOS Seatbelt command-line sandbox. */
internal class MacOsPdfRendererLauncher(
    private val javaHome: Path,
    private val bundle: Path,
    private val workerError: ProcessBuilder.Redirect = ProcessBuilder.Redirect.DISCARD,
) : PdfWorkerLauncher {
    /** Starts a worker with access only to its runtime, renderer bundle, staged PDF, and private temp folder. */
    override fun start(snapshot: Path): Process {
        check(macRendererSandboxAvailable()) { "An isolated PDF renderer is unavailable on this system" }
        val java = javaHome.resolve("bin/java").toRealPath()
        check(Files.isExecutable(java)) { "The PDF renderer JVM is unavailable" }
        val area = Files.createTempDirectory(snapshot.parent.parent, "pdf-renderer-")
        try {
            val workerTemp = Files.createDirectory(area.resolve("tmp"))
            val profile = area.resolve("renderer.sb")
            Files.writeString(profile, profile(snapshot, workerTemp, java))
            val process =
                ProcessBuilder(command(snapshot, profile, workerTemp, java))
                    .directory(workerTemp.toFile())
                    .redirectError(workerError)
                    .also { configureWorkerEnvironment(it.environment(), workerTemp) }
                    .start()
            process.onExit().whenComplete { _, _ -> removeTemporaryArea(area) }
            return process
        } catch (failure: Exception) {
            removeTemporaryArea(area)
            throw failure
        }
    }

    /** Supplies a sandbox-owned home for HotSpot without inheriting the caller's environment. */
    internal fun configureWorkerEnvironment(
        environment: MutableMap<String, String>,
        workerTemp: Path,
    ) {
        val privateHome = workerTemp.toRealPath().toString()
        environment.clear()
        // HotSpot's native macOS startup expects HOME if its account lookup fails inside Seatbelt.
        environment["HOME"] = privateHome
    }

    /** Returns the fixed launcher argument vector without a shell or document-controlled options. */
    internal fun command(
        snapshot: Path,
        profile: Path,
        workerTemp: Path,
        java: Path = javaHome.resolve("bin/java"),
    ): List<String> {
        require(Files.isRegularFile(snapshot, NOFOLLOW_LINKS)) { "The staged PDF is unavailable" }
        require(Files.isRegularFile(profile, NOFOLLOW_LINKS)) { "The PDF renderer profile is unavailable" }
        require(Files.isDirectory(workerTemp, NOFOLLOW_LINKS)) { "The PDF renderer temp directory is unavailable" }
        require(
            listOf("danny-pdf-renderer.jar", "kotlin-stdlib.jar", "lib/libpdfium.dylib")
                .all { Files.isRegularFile(bundle.resolve(it), NOFOLLOW_LINKS) },
        ) { "The PDF renderer bundle is incomplete" }
        return listOf(
            SANDBOX_EXEC.toString(),
            "-f",
            profile.toString(),
            "--",
            java.toString(),
            "-Xmx64m",
            // This one-shot worker does not need the bundled VM's shared class archive.
            "-Xshare:off",
            "-XX:-UsePerfData",
            "-Djava.io.tmpdir=${workerTemp.toRealPath()}",
            "--enable-native-access=ALL-UNNAMED",
            "-cp",
            "${bundle.toRealPath().resolve("danny-pdf-renderer.jar")}:${bundle.toRealPath().resolve("kotlin-stdlib.jar")}",
            PdfiumWorker::class.java.name,
            bundle.toRealPath().resolve("lib/libpdfium.dylib").toString(),
            snapshot.toRealPath().toString(),
        )
    }

    /** Builds a read-only profile for inputs and the runtime with writes confined to one temporary folder. */
    internal fun profile(
        snapshot: Path,
        workerTemp: Path,
        java: Path = javaHome.resolve("bin/java"),
        systemReadPaths: List<Path> = listOf(Path.of("/System/Library"), Path.of("/usr/lib"), Path.of("/etc")),
    ): String {
        val paths = listOf(javaHome, bundle) + systemReadPaths
        val readPaths = paths.map { profilePath(it.toRealPath()) }
        val ancestors =
            (paths + listOf(snapshot, workerTemp))
                .flatMap { path ->
                    generateSequence(path.toRealPath().parent) { it.parent }.toList()
                }.distinct()
        val runtimePaths = paths.filterNot { it == Path.of("/etc") }.joinToString(" ") { "(subpath ${profilePath(it.toRealPath())})" }
        return buildString {
            appendLine("(version 1)")
            appendLine("(deny default)")
            appendLine("(allow process-exec (literal ${profilePath(java.toRealPath())}))")
            appendLine("(allow process-fork)")
            appendLine("(allow sysctl-read)")
            // Use the host OS rules for dyld shared cache discovery.
            appendLine("(import \"dyld-support.sb\")")
            appendLine("(allow file-read* file-test-existence (literal \"/\"))")
            appendLine("(allow file-read-metadata ${ancestors.joinToString(" ") { "(literal ${profilePath(it)})" }})")
            appendLine("(allow file-read* (subpath ${profilePath(workerTemp.toRealPath())}))")
            appendLine("(allow file-map-executable $runtimePaths)")
            appendLine(
                "(allow file-read* ${readPaths.joinToString(" ") { "(subpath $it)" }} (literal ${profilePath(snapshot.toRealPath())}))",
            )
            appendLine("(allow file-read* (literal \"/dev/null\") (literal \"/dev/random\") (literal \"/dev/urandom\"))")
            appendLine("(allow file-write* (subpath ${profilePath(workerTemp.toRealPath())}) (literal \"/dev/null\"))")
        }
    }

    private fun profilePath(path: Path): String = "\"${path.toString().replace("\\", "\\\\").replace("\"", "\\\"")}\""

    private fun removeTemporaryArea(area: Path) {
        try {
            Files.walk(area).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
        } catch (_: IOException) {
            // The parent staging lease still owns and removes the managed PDF snapshot.
        }
    }

    private companion object {
        val SANDBOX_EXEC: Path = Path.of("/usr/bin/sandbox-exec")
    }
}

/** Checks for the fixed Seatbelt launcher without starting a worker or opening a document. */
internal fun macRendererSandboxAvailable(): Boolean = Files.isExecutable(Path.of("/usr/bin/sandbox-exec"))
