/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

@file:Suppress("ktlint:standard:no-wildcard-imports")

package de.heckenmann.danny.ui.conversation

import de.heckenmann.danny.ui.agents.*
import de.heckenmann.danny.ui.application.*
import de.heckenmann.danny.ui.canvas.*
import de.heckenmann.danny.ui.components.*
import de.heckenmann.danny.ui.conversation.*
import de.heckenmann.danny.ui.files.*
import de.heckenmann.danny.ui.modal.*
import de.heckenmann.danny.ui.settings.*
import de.heckenmann.danny.ui.status.*
import de.heckenmann.danny.ui.todo.*
import de.heckenmann.danny.ui.workspace.*
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Verifies visibility of the older-history loading indicator.
 */
class OlderHistoryLoadingIndicatorVisibilityTest {
    @Test
    fun `hides loading indicator when older history is exhausted`() {
        assertFalse(
            shouldShowOlderHistoryLoadingIndicator(
                isLoadingOlder = true,
                hasMoreHistory = false,
            ),
        )
        assertTrue(
            shouldShowOlderHistoryLoadingIndicator(
                isLoadingOlder = true,
                hasMoreHistory = true,
            ),
        )
    }
}
