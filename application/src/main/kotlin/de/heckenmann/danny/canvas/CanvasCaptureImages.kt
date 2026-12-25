/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.workspace.rangeSource
import de.heckenmann.danny.workspace.readCompleteBytes
import java.nio.file.Path

/** Resolves legacy absolute references only within the managed root, then reads a registered, bounded file. */
internal fun InMemoryCanvasService.readCaptureImage(reference: String): ByteArray {
    val relative = managedImageReference(reference)
    val record = requireNotNull(workspaceFileService.resolveFileForRange(relative)) { "Canvas image is not a managed workspace file" }
    return workspaceFileService.rangeSource(record.id).openFileRead().use { source ->
        source.readCompleteBytes(CanvasCaptureLimits.MAX_IMAGE_BYTES)
    }
}

internal fun InMemoryCanvasService.normalizeImageReferences(figures: List<CanvasFigureSnapshot>): List<CanvasFigureSnapshot> =
    figures.map { figure ->
        if (figure.type == "image") {
            runCatching { figure.copy(content = managedImageReference(figure.content)) }.getOrDefault(figure)
        } else {
            figure
        }
    }

private fun InMemoryCanvasService.managedImageReference(reference: String): String {
    val path = Path.of(reference)
    if (!path.isAbsolute) return reference
    val root = workspaceFileService.workspaceRoot()
    require(path.normalize().startsWith(root)) { "Canvas image is outside the managed workspace" }
    return root.relativize(path.normalize()).toString()
}
