/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

/** Verifies that an explicit replacement cannot omit or substitute an invalid revision token. */
class TextFileWriteIntentTest {
    @Test
    fun `a canonical content digest identifies replacement intent`() {
        val digest = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        val replacement = TextFileWriteIntent.Replace(digest)
        assertEquals(digest, replacement.expectedSha256)
        assertNotEquals<TextFileWriteIntent>(TextFileWriteIntent.CreateOnly, replacement)
    }

    @Test
    fun `replacement rejects an absent or noncanonical digest`() {
        listOf("", "a".repeat(63), "a".repeat(65), "G".repeat(64), "A".repeat(64)).forEach { digest ->
            assertFailsWith<IllegalArgumentException> { TextFileWriteIntent.Replace(digest) }
        }
    }
}
