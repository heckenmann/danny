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
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** Starts the renderer in a Windows AppContainer with only its private staged document and worker pipes. */
internal class WindowsPdfRendererLauncher(
    private val javaHome: Path,
    private val bundle: Path,
    private val errorFile: Path? = null,
) : PdfWorkerLauncher {
    private val profiles = ConcurrentHashMap<Path, WindowsAppContainerProfile>()
    private val workerAreas = ConcurrentHashMap<Path, MutableSet<Path>>()

    /** Copies the selected PDF into private worker storage before launching the isolated renderer. */
    override fun start(snapshot: Path): Process {
        check(windowsRendererSandboxAvailable(System.getProperty("os.name"))) {
            "An isolated PDF renderer is unavailable on this system"
        }
        val java = javaHome.resolve("bin/java.exe").toRealPath()
        require(Files.isRegularFile(snapshot, NOFOLLOW_LINKS)) { "The staged PDF is unavailable" }
        val library = bundle.resolve("bin/pdfium.dll")
        require(
            listOf("danny-pdf-renderer.jar", "kotlin-stdlib.jar").all { Files.isRegularFile(bundle.resolve(it), NOFOLLOW_LINKS) } &&
                Files.isRegularFile(library, NOFOLLOW_LINKS),
        ) { "The PDF renderer bundle is incomplete" }

        val snapshotKey = snapshot.toAbsolutePath().normalize()
        val profile = profiles.computeIfAbsent(snapshotKey) { WindowsAppContainerProfile(profileName(snapshotKey)) }
        val areas = workerAreas.computeIfAbsent(snapshotKey) { ConcurrentHashMap.newKeySet<Path>() }
        var area: Path? = null
        try {
            area = Files.createTempDirectory(profile.storageDirectory(), "pdf-renderer-")
            areas.add(area)
            val input = area.resolve("document.pdf")
            // Create a fresh file in the profile so it inherits the destination directory attributes.
            Files.newInputStream(snapshot, NOFOLLOW_LINKS).use { Files.copy(it, input) }
            val process =
                profile.start(
                    java,
                    arguments(area, library, input),
                    area,
                    errorFile,
                )
            val temporaryArea = area
            process.onExit().whenComplete { _, _ -> removeWorkerArea(areas, temporaryArea) }
            return process
        } catch (failure: Exception) {
            area?.let { removeWorkerArea(areas, it) }
            throw failure
        }
    }

    /** Removes the document-specific profile after the session has stopped its renderer. */
    override fun close(snapshot: Path) {
        val snapshotKey = snapshot.toAbsolutePath().normalize()
        workerAreas.remove(snapshotKey)?.let(::removeWorkerAreas)
        profiles.remove(snapshotKey)?.close()
    }

    private fun removeWorkerArea(
        areas: MutableSet<Path>,
        area: Path,
    ) {
        synchronized(areas) {
            if (areas.remove(area)) removeTemporaryArea(area)
        }
    }

    private fun removeWorkerAreas(areas: MutableSet<Path>) {
        synchronized(areas) {
            areas.toList().forEach { area ->
                if (areas.remove(area)) removeTemporaryArea(area)
            }
        }
    }

    internal fun profileName(snapshot: Path): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(snapshot.toString().toByteArray(Charsets.UTF_8))
        val suffix = digest.take(16).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        return "heckenmann.danny.pdf.$suffix"
    }

    /** Returns the fixed worker command line; no input path is interpreted as an option or command. */
    internal fun arguments(
        workerTemp: Path,
        library: Path = bundle.resolve("bin/pdfium.dll"),
        snapshot: Path,
    ): List<String> {
        require(workerTemp.isAbsolute && library.isAbsolute && snapshot.isAbsolute)
        return listOf(
            "-Xmx64m",
            "-XX:-UsePerfData",
            "-Djava.io.tmpdir=$workerTemp",
            "-Duser.home=$workerTemp",
            "--enable-native-access=ALL-UNNAMED",
            "-cp",
            "${bundle.toAbsolutePath().normalize().resolve("danny-pdf-renderer.jar")};" +
                bundle.toAbsolutePath().normalize().resolve("kotlin-stdlib.jar"),
            PdfiumWorker::class.java.name,
            library.toAbsolutePath().normalize().toString(),
            snapshot.toAbsolutePath().normalize().toString(),
        )
    }

    private fun removeTemporaryArea(area: Path) {
        try {
            Files.walk(area).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
        } catch (failure: IOException) {
            throw IOException("The isolated PDF worker files could not be removed", failure)
        }
    }
}

/** Checks whether this Windows build can attempt the fixed AppContainer process launch. */
internal fun windowsRendererSandboxAvailable(
    osName: String,
    systemRoot: Path? = System.getenv("SystemRoot")?.let(Path::of),
): Boolean {
    if (!osName.startsWith("Windows", ignoreCase = true)) return false
    val root = systemRoot ?: return false
    return listOf("System32/kernel32.dll", "System32/userenv.dll", "System32/ole32.dll", "System32/advapi32.dll")
        .all { Files.isRegularFile(root.resolve(it)) }
}
