/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.MAX_CANVAS_SVG_IMPORT_BYTES
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceFileRead

/** Reads a selected workspace SVG using the same byte budget as the native Canvas picker. */
internal fun WorkspaceFilePort.readSvgForCanvas(fileId: String): String =
    readSvgForCanvas(
        { openFileRead(fileId) },
        ::readFileRange,
        ::closeFileRead,
    )

/** Validates the read revision and releases the ticket even when the file is rejected. */
internal fun readSvgForCanvas(
    open: () -> WorkspaceFileRead,
    read: (String, Long, Int) -> ByteArray,
    close: (String) -> Unit,
): String =
    readBoundedWorkspaceContent(
        open,
        read,
        close,
        MAX_CANVAS_SVG_IMPORT_BYTES,
        "SVG input exceeds the 1 MiB limit.",
    ).decodeToString()
