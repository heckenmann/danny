/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import de.heckenmann.danny.protocol.PdfViewerPort
import de.heckenmann.danny.protocol.WorkspaceFilePort
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** Supplies PDF preview only for a complete application bundle with a platform sandbox executable. */
internal fun installedPdfViewer(files: WorkspaceFilePort): PdfViewerPort? {
    val osName = System.getProperty("os.name")
    if (!rendererSandboxAvailable(osName) &&
        !macRendererSandboxAvailableFor(osName) &&
        !windowsRendererSandboxAvailable(osName)
    ) {
        return null
    }
    val resources = System.getProperty("compose.application.resources.dir")?.let(Path::of) ?: return null
    val javaHome = Path.of(System.getProperty("java.home"))
    val java = javaHome.resolve(if (osName.startsWith("Windows", ignoreCase = true)) "bin/java.exe" else "bin/java")
    if (!Files.isExecutable(java)) return null
    val bundle = installedRendererBundle(resources, osName) ?: return null
    // Each managed document creates its own owner-only temporary directory and owns its cleanup.
    val staging = Path.of(System.getProperty("java.io.tmpdir"))
    val launcher =
        when {
            osName.startsWith("Linux", ignoreCase = true) -> LinuxPdfRendererLauncher(javaHome, bundle)
            osName.startsWith("Windows", ignoreCase = true) -> WindowsPdfRendererLauncher(javaHome, bundle)
            else -> MacOsPdfRendererLauncher(javaHome, bundle)
        }
    return PdfViewerPort { fileId -> PdfManagedDocument.open(files, fileId, staging, launcher) }
}

/** Resolves only the fixed application resources directory, never a path from a document. */
internal fun installedRendererBundle(
    resources: Path,
    osName: String = System.getProperty("os.name"),
): Path? {
    if (!resources.isAbsolute) return null
    val library =
        when {
            osName.startsWith("Linux", ignoreCase = true) -> "lib/libpdfium.so"
            osName.startsWith("Mac", ignoreCase = true) || osName.startsWith("Darwin", ignoreCase = true) -> "lib/libpdfium.dylib"
            osName.startsWith("Windows", ignoreCase = true) -> "bin/pdfium.dll"
            else -> return null
        }
    val bundle = resources.resolve("pdf-renderer")
    return bundle.takeIf {
        Files.isDirectory(bundle, NOFOLLOW_LINKS) &&
            Files.isDirectory(bundle.resolve(library.substringBefore('/')), NOFOLLOW_LINKS) &&
            listOf("danny-pdf-renderer.jar", "kotlin-stdlib.jar", library).all { name ->
                Files.isRegularFile(bundle.resolve(name), NOFOLLOW_LINKS)
            }
    }
}

private fun macRendererSandboxAvailableFor(osName: String): Boolean =
    (osName.startsWith("Mac", ignoreCase = true) || osName.startsWith("Darwin", ignoreCase = true)) &&
        macRendererSandboxAvailable()
