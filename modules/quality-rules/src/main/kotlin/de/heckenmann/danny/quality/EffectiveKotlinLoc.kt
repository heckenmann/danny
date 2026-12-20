/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.quality

/** Counts source lines for the per-file limit, excluding blank and comment-only lines. */
internal fun effectiveKotlinLoc(lines: List<String>): Int {
    var inBlockComment = false
    var count = 0
    lines.forEach { line ->
        var trimmed = line.trim()
        if (trimmed.isEmpty()) return@forEach
        if (inBlockComment) {
            if (trimmed.contains("*/")) {
                trimmed = trimmed.substringAfter("*/").trim()
                inBlockComment = false
                if (trimmed.isEmpty()) return@forEach
            } else {
                return@forEach
            }
        }
        while (trimmed.startsWith("/*")) {
            if (!trimmed.contains("*/")) {
                inBlockComment = true
                return@forEach
            }
            trimmed = trimmed.substringAfter("*/").trim()
            if (trimmed.isEmpty()) return@forEach
        }
        if (trimmed.startsWith("//")) return@forEach
        count++
    }
    return count
}
