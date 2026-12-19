/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.protocol.CanvasBatchOperation

internal fun CanvasBatchOperation.required(field: String): Double {
    val value =
        when (field) {
            "x" -> x
            "y" -> y
            "x1" -> x1
            "y1" -> y1
            "width" -> width
            "height" -> height
            "centerX" -> centerX
            "centerY" -> centerY
            "radius" -> radius
            "x2" -> x2
            "y2" -> y2
            "deltaX" -> deltaX
            "deltaY" -> deltaY
            else -> error("Unknown numeric field '$field'.")
        } ?: error("$action requires $field.")
    require(value.toFloat().isFinite()) { "$field must be finite." }
    return value
}

internal fun CanvasBatchOperation.requiredText(): String = requireNotNull(text) { "createText requires text." }
