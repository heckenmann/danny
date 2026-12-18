/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.components

import de.heckenmann.danny.protocol.ProtocolOperationException

/** Converts a protocol failure into a presentation-safe status message. */
internal fun Throwable.toUiErrorMessage(): String =
    when (this) {
        is ProtocolOperationException -> "${error.summary}: ${error.detail}"
        else -> "Operation failed"
    }
