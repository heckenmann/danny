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

/** Supplies PDF preview only for a complete Linux application bundle with a sandbox executable. */
internal fun installedPdfViewer(files: WorkspaceFilePort): PdfViewerPort? {
    if (!rendererSandboxAvailable(System.getProperty("os.name"))) return null
    val resources = System.getProperty("compose.application.resources.dir")?.let(Path::of) ?: return null
    val javaHome = Path.of(System.getProperty("java.home"))
    if (!Files.isExecutable(javaHome.resolve("bin/java"))) return null
    val bundle = installedRendererBundle(resources) ?: return null
    // Each managed document creates its own owner-only temporary directory and owns its cleanup.
    val staging = Path.of(System.getProperty("java.io.tmpdir"))
    val launcher = LinuxPdfRendererLauncher(javaHome, bundle)
    return PdfViewerPort { fileId -> PdfManagedDocument.open(files, fileId, staging, launcher) }
}

/** Resolves only the fixed application resources directory, never a path from a document. */
internal fun installedRendererBundle(resources: Path): Path? {
    if (!resources.isAbsolute) return null
    val bundle = resources.resolve("pdf-renderer")
    return bundle.takeIf {
        Files.isDirectory(bundle, NOFOLLOW_LINKS) &&
            Files.isDirectory(bundle.resolve("lib"), NOFOLLOW_LINKS) &&
            listOf("danny-pdf-renderer.jar", "kotlin-stdlib.jar", "lib/libpdfium.so").all { name ->
                Files.isRegularFile(bundle.resolve(name), NOFOLLOW_LINKS)
            }
    }
}
