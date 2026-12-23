/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Keeps extraction diagnostics separate from the document text shown to the model. */
internal fun JsonObjectBuilder.putWorkspacePdfText(text: String) {
    put("content", text)
    if (text.isBlank()) {
        put(
            "warning",
            buildJsonObject {
                put("code", "NO_EXTRACTABLE_PDF_TEXT")
                put(
                    "message",
                    "No extractable text was found. This does not mean the PDF is empty. " +
                        "For an image-only scan, run OCR first, then retry text extraction.",
                )
            },
        )
    }
}
