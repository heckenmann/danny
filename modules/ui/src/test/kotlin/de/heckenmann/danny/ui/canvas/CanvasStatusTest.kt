/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

class CanvasStatusTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `SVG warnings stay compact until the user opens details`() {
        val details = "Opacity changed.\nText flattened."
        compose.setContent { MaterialTheme { CanvasStatus(SVG_WARNING_PREFIX + details) } }
        compose.onNodeWithText(details).assertDoesNotExist()
        compose.onNodeWithContentDescription("Show SVG import warnings").performClick()
        compose.onNodeWithText(details).assertExists()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText(details).assertDoesNotExist()
    }
}
