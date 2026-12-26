/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.util.Base64
import kotlin.io.path.fileSize

internal object WorkspaceImageMetadata {
    fun info(path: java.nio.file.Path): WorkspaceImageInfo {
        val dimensions = ImageHeaderReader.dimensions(path)
        return WorkspaceImageInfo(
            width = dimensions.width,
            height = dimensions.height,
            mimeType = WorkspaceFilePaths.detectMimeType(path),
            sizeBytes = path.fileSize(),
            sha256 = WorkspaceFilePaths.sha256(path, cancellable = true),
        )
    }

    fun bytes(path: java.nio.file.Path): WorkspaceImageBytes =
        WorkspaceImageBytes(
            mimeType = WorkspaceFilePaths.detectMimeType(path),
            base64 = Base64.getEncoder().encodeToString(readWorkspacePreviewBytes(path, MAX_BASE64_BYTES)),
        )

    private const val MAX_BASE64_BYTES = 8L * 1024L * 1024L
}
