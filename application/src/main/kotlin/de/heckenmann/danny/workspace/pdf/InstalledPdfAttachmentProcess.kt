/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** Discovers the parser only at the fixed installed Linux resource location. */
internal fun installedPdfAttachmentProcess(): PdfAttachmentProcess? {
    val resources = System.getProperty("compose.application.resources.dir")?.let(Path::of) ?: return null
    return installedPdfAttachmentProcess(resources, Path.of(System.getProperty("java.home")))
}

/** Constructs an isolated parser from the supplied application image resources and runtime. */
internal fun installedPdfAttachmentProcess(
    resources: Path,
    javaHome: Path,
): PdfAttachmentProcess? {
    if (!LinuxPdfAttachmentSandbox.isAvailable()) return null
    if (!Files.isExecutable(javaHome.resolve("bin/java"))) return null
    val jars = installedAttachmentJars(resources) ?: return null
    return PdfAttachmentProcess(LinuxPdfAttachmentSandbox(javaHome, jars)::launch)
}

/** Resolves the exact packaging manifest without adding unrelated files from the resource tree. */
internal fun installedAttachmentJars(resources: Path): List<Path>? {
    if (!resources.isAbsolute) return null
    val root = resources.resolve("pdf-attachments")
    if (!Files.isDirectory(root, NOFOLLOW_LINKS)) return null
    return attachmentJarNames.map(root::resolve).takeIf { jars -> jars.all { Files.isRegularFile(it, NOFOLLOW_LINKS) } }
}

private val attachmentJarNames =
    listOf(
        "danny-pdf-attachment-worker.jar",
        "annotations.jar",
        "commons-logging.jar",
        "fontbox.jar",
        "kotlin-stdlib.jar",
        "pdfbox.jar",
        "pdfbox-io.jar",
    )
