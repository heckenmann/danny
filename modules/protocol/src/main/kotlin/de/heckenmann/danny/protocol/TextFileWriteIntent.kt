/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

private val SHA256_HEX = Regex("[0-9a-f]{64}")

/** Explicit destination precondition, assessed by the filesystem owner before publication. */
sealed interface TextFileWriteIntent {
    /** Publish only at an absent destination; an existing entry is a conflict. */
    data object CreateOnly : TextFileWriteIntent

    /** Replace a regular file only after verifying its expected content revision. */
    data class Replace(
        /** Lowercase hexadecimal SHA-256 from the complete, originally observed file bytes. */
        val expectedSha256: String,
    ) : TextFileWriteIntent {
        init {
            require(expectedSha256.matches(SHA256_HEX)) { "Invalid expected file revision" }
        }
    }
}
