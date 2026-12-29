/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.office

/** The workbook is readable, but the selected sheet exceeds the supported cell area or text budget. */
internal class SpreadsheetWorksheetLimitException(
    message: String,
) : IllegalArgumentException(message)

internal inline fun requireWorksheetSize(
    condition: Boolean,
    message: () -> String,
) {
    if (!condition) throw SpreadsheetWorksheetLimitException(message())
}
