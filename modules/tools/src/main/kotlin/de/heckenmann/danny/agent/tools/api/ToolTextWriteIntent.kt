/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.api

private val revisionFormat = Regex("[0-9a-f]{64}")

/** Model-visible precondition for changing a text file. */
sealed interface ToolTextWriteIntent {
    /** Reject a destination that already exists. */
    data object CreateOnly : ToolTextWriteIntent

    /** Replace only the explicitly observed complete revision. */
    data class Replace(
        /** Revision returned along with a complete text read. */
        val expectedRevision: String,
    ) : ToolTextWriteIntent {
        init {
            require(expectedRevision.matches(revisionFormat)) { "Invalid expected revision" }
        }
    }
}

/** Bounded complete text and its matching write precondition. */
data class ToolEditableText(
    /** Complete UTF-8 content, never a preview. */
    val content: String,
    /** Revision of the exact bytes that produced [content]. */
    val revision: String,
)
