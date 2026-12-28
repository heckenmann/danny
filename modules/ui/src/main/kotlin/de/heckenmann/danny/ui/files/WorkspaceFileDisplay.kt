/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle
import java.util.Locale

private val nameParts = Regex("[0-9]+|[^0-9]+")
private const val DECIMAL_FILE_UNIT = 1_000.0
private val byteUnits = listOf("B", "KB", "MB", "GB")

/** Natural, case-insensitive ordering with a deterministic tie break and no integer conversion. */
internal val workspaceNaturalNameOrder =
    Comparator<String> { left, right ->
        val a = nameParts.findAll(left).iterator()
        val b = nameParts.findAll(right).iterator()
        var comparison = 0
        while (a.hasNext() && b.hasNext() && comparison == 0) {
            val x = a.next().value
            val y = b.next().value
            comparison =
                if (x[0] in '0'..'9' && y[0] in '0'..'9') {
                    compareNumericNameParts(x, y)
                } else {
                    x.compareTo(y, ignoreCase = true)
                }
        }
        when {
            comparison != 0 -> comparison
            a.hasNext() -> 1
            b.hasNext() -> -1
            else -> left.compareTo(right)
        }
    }

private fun compareNumericNameParts(
    left: String,
    right: String,
): Int {
    val a = left.trimStart('0')
    val b = right.trimStart('0')
    return a.length.compareTo(b.length).takeIf { it != 0 }
        ?: a.compareTo(b).takeIf { it != 0 }
        ?: left.length.compareTo(right.length)
}

/** Formats nonnegative bytes as compact decimal units using the current locale. */
internal fun formatWorkspaceFileSize(
    bytes: Long,
    locale: Locale = Locale.getDefault(Locale.Category.FORMAT),
): String {
    require(bytes >= 0) { "A file size cannot be negative" }
    var amount = bytes.toDouble()
    var unit = 0
    while (amount >= DECIMAL_FILE_UNIT && unit < byteUnits.lastIndex) {
        amount /= DECIMAL_FILE_UNIT
        unit++
    }
    val format =
        NumberFormat.getNumberInstance(locale).apply {
            isGroupingUsed = false
            maximumFractionDigits = if (unit == 0) 0 else 1
        }
    return "${format.format(amount)} ${byteUnits[unit]}"
}

/** Parses the server's UTC metadata consistently even when fractional seconds vary. */
internal fun workspaceFileTimestamp(value: String?): Instant? =
    value?.let { timestamp ->
        try {
            Instant.parse(timestamp)
        } catch (_: DateTimeParseException) {
            null
        }
    }

/** Displays the modification time in the desktop user's configured time zone and format locale. */
internal fun formatWorkspaceFileTimestamp(value: String?): String =
    workspaceFileTimestamp(value)
        ?.let {
            DateTimeFormatter
                .ofLocalizedDateTime(FormatStyle.SHORT)
                .withLocale(Locale.getDefault(Locale.Category.FORMAT))
                .withZone(ZoneId.systemDefault())
                .format(it)
        }.orEmpty()
