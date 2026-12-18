/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.conversation.live

/** One unchanged span or replacement slot in a paragraph; numeric tokens are individual digits. */
internal data class LiveTextPiece(
    val previous: String,
    val current: String,
) {
    /** Whether this slot contains a replacement rather than unchanged surrounding text. */
    val changed: Boolean get() = previous != current
}
