/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable
import java.util.UUID

/** Request for server-generated follow-up questions for one completed assistant turn. */
@Serializable
data class ConversationSuggestionRequest(
    /** Completed assistant entry to use when generating suggestions. */
    val assistantEntryId: String,
    /** Earlier suggestions supplied so the same questions need not be returned again. */
    val previousQuestions: List<String> = emptyList(),
) {
    init {
        requireCanonicalUuid(assistantEntryId)
        require(previousQuestions.size <= MAX_SUGGESTION_COUNT) { "At most $MAX_SUGGESTION_COUNT previous questions are supported" }
        require(previousQuestions.all { it.length <= MAX_QUESTION_LENGTH }) { "Previous questions exceed the supported length" }
    }
}

/** Result of a suggestion request; an empty list means that no safe suggestions are available. */
@Serializable
data class ConversationSuggestionResult(
    /** Assistant entry for which these suggestions were produced. */
    val assistantEntryId: String,
    /** Follow-up questions that passed validation, empty if none did. */
    val questions: List<String>,
)

/** Notification emitted after a successful assistant response has been persisted. */
@Serializable
data class ConversationCompletionEvent(
    /** Assistant entry that was successfully persisted. */
    val assistantEntryId: String,
    /** Timeline position of the completed entry, when known. */
    val timelineSequence: Long?,
)

/** Server-owned operation for generating non-persistent follow-up question inspiration. */
interface ConversationSuggestionPort {
    /** Generates validated follow-up questions without exposing tools to the provider. */
    suspend fun generate(
        request: ConversationSuggestionRequest,
        token: CancellationToken,
    ): ConversationSuggestionResult

    /** Registers a listener for successful persisted assistant responses. */
    fun addCompletionListener(listener: (ConversationCompletionEvent) -> Unit): AutoCloseable
}

/** Maximum number of questions accepted in one suggestion batch. */
const val MAX_SUGGESTION_COUNT: Int = 5

/** Maximum number of characters accepted in one suggestion. */
const val MAX_QUESTION_LENGTH: Int = 140

private fun requireCanonicalUuid(value: String) {
    val canonical = runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)
    require(canonical) { "Assistant entry ID must be a canonical UUID" }
}
