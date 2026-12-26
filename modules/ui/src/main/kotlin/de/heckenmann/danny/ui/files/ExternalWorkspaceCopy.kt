/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import java.io.Closeable
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

private val forbiddenLocalName = Regex("[<>:\"/\\\\|?*\\p{Cntrl}]")
private val windowsDevice = Regex("CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³]")

// These are programs or launch indirections, not documents for the desktop chooser.
private val launchExtensions =
    setOf(
        "app",
        "appimage",
        "bat",
        "cmd",
        "com",
        "command",
        "cpl",
        "desktop",
        "exe",
        "hta",
        "js",
        "jse",
        "lnk",
        "msc",
        "msi",
        "msp",
        "pif",
        "ps1",
        "reg",
        "scf",
        "scr",
        "sh",
        "url",
        "vb",
        "vbe",
        "vbs",
        "webloc",
        "workflow",
        "wsf",
        "wsh",
    )

/** One completed client-side copy; close it when an application has not taken it over. */
internal class ExternalWorkspaceCopy(
    /** Path in a new private client staging directory, never the server's path. */
    val file: Path,
) : Closeable {
    override fun close() {
        Files.deleteIfExists(file)
        Files.deleteIfExists(file.parent)
    }
}

/** Uses only a safe leaf name while retaining the extension used for platform associations. */
internal fun externalWorkspaceLeaf(relativePath: String): String {
    val name = relativePath.replace('\\', '/').substringAfterLast('/')
    require(name.isNotBlank() && !name.endsWith('.') && !name.endsWith(' ')) { "This file name cannot be opened externally." }
    require(
        !forbiddenLocalName.containsMatchIn(name) && !windowsDevice.matches(name.substringBefore('.').trimEnd().uppercase(Locale.ROOT)),
    ) {
        "This file name cannot be opened externally."
    }
    require(name.substringAfterLast('.', "").lowercase(Locale.ROOT) !in launchExtensions) {
        "Executables and shortcuts cannot be opened this way."
    }
    return name
}

/** Streams authorized managed content to a distinct client-local copy. Call off the UI thread. */
internal fun WorkspaceFilePort.prepareExternalWorkspaceCopy(
    file: WorkspaceFile,
    ensureActive: () -> Unit,
): ExternalWorkspaceCopy {
    val leaf = externalWorkspaceLeaf(file.relativePath)
    ensureActive()
    val directory = Files.createTempDirectory("danny-open-")
    val copy = ExternalWorkspaceCopy(directory.resolve(leaf))
    try {
        exportToNewLocalFile(file.id, copy.file, ensureActive) { _, _ -> }
        ensureActive()
        return copy
    } catch (failure: Exception) {
        runCatching { copy.close() }.exceptionOrNull()?.let(failure::addSuppressed)
        throw failure
    }
}
