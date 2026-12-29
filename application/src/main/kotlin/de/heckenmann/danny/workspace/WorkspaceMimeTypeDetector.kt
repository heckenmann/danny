/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import org.apache.tika.Tika
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.fileSize

/** Detects workspace MIME types from bounded file content. */
@Component
class WorkspaceMimeTypeDetector(
    private val tika: Tika = Tika(),
) {
    /** Detects a MIME type from the first bounded content bytes. */
    fun detect(path: Path): String {
        val bytes = Files.newInputStream(path).use { it.readNBytes(MAX_DETECTION_BYTES) }
        return detect(bytes).ifBlank { WorkspaceFilePaths.detectMimeType(path) }
    }

    /** Detects a MIME type from already authorization-bounded content bytes. */
    fun detect(bytes: ByteArray): String = tika.detect(bytes).trim().ifBlank { "application/octet-stream" }

    /** Uses persisted MIME metadata or sniffs bytes captured by the same bounded read. */
    internal fun forBoundedRead(
        record: WorkspaceFileRecord,
        bytes: ByteArray,
    ): String = if (record.sha256 == null) detect(bytes) else record.mimeType

    /** Applies the ordinary sniffing limit to an already-read native analysis payload. */
    internal fun detectNativeAnalysisMime(bytes: ByteArray): String {
        require(bytes.isNotEmpty()) { "Workspace file is empty" }
        return detect(if (bytes.size > MAX_DETECTION_BYTES) bytes.copyOf(MAX_DETECTION_BYTES) else bytes)
    }

    /** Builds content-derived metadata for a managed workspace file. */
    fun metadata(
        path: Path,
        storedMimeType: String,
    ): WorkspaceMimeTypeInfo {
        val bytes = Files.newInputStream(path).use { it.readNBytes(MAX_DETECTION_BYTES) }
        require(bytes.isNotEmpty()) { "Workspace file is empty" }
        return WorkspaceMimeTypeInfo(
            detectedMimeType = tika.detect(bytes).trim().ifBlank { "application/octet-stream" },
            storedMimeType = storedMimeType,
            sizeBytes = path.fileSize(),
            sha256 = WorkspaceFilePaths.sha256(path, cancellable = true),
        )
    }

    private companion object {
        const val MAX_DETECTION_BYTES = 1024 * 1024
    }
}
