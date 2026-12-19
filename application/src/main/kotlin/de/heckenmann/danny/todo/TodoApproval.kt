/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.todo

/**
 * Trusted main-model feedback from a successfully reviewed worker request.
 *
 * @property feedback User-facing result of the completed main-model review
 * @property conversationRequestId Original worker request invalidated by conversation reset
 */
data class TodoApproval(
    val feedback: String,
    val conversationRequestId: String,
)
