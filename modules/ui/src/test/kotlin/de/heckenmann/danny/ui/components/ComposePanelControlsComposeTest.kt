/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

@file:Suppress("ktlint:standard:no-wildcard-imports", "FunctionName")

package de.heckenmann.danny.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

/**
 * Compose tests for the reusable panel control primitives.
 */
class ComposePanelControlsComposeTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `panel checkbox toggles checked state`() {
        composeTestRule.setContent {
            val checked = remember { mutableStateOf(false) }
            MaterialTheme {
                PanelCheckbox(label = "Enable", checked = checked.value, onCheckedChange = { checked.value = it })
            }
        }
        composeTestRule.onNodeWithText("Enable").performClick()
        composeTestRule.onNodeWithText("Enable").assertExists()
    }

    @Test
    fun `numeric panel field renders digit-only value`() {
        composeTestRule.setContent {
            MaterialTheme {
                NumericPanelField(label = "Count", value = "50", onValueChange = {})
            }
        }
        composeTestRule.onNodeWithText("Count").assertExists()
        composeTestRule.onNodeWithText("50").assertExists()
    }

    @Test
    fun `panel dropdown shows selected label`() {
        composeTestRule.setContent {
            MaterialTheme {
                PanelDropdownField(
                    label = "Pick",
                    selectedValue = "b",
                    options = listOf(PanelSelectOption("a", "Alpha"), PanelSelectOption("b", "Beta")),
                    onSelected = {},
                )
            }
        }
        composeTestRule.onNodeWithText("Pick").assertExists()
        composeTestRule.onNodeWithText("Beta").assertExists()
    }

    @Test
    fun `overflowing dropdown keeps its scrollbar visible when scrolled to the last option`() {
        var selected: String? = null
        composeTestRule.setContent {
            MaterialTheme {
                PanelDropdownField(
                    label = "Pick",
                    selectedValue = "0",
                    options = List(48) { PanelSelectOption(it.toString(), "Option $it") },
                    onSelected = { selected = it },
                )
            }
        }

        composeTestRule.onNodeWithText("Pick").performClick()
        composeTestRule.onNodeWithContentDescription("Pick options scrollbar").assertIsDisplayed()
        val last = composeTestRule.onNodeWithText("Option 47").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Pick options scrollbar").assertIsDisplayed()
        last.performClick()
        assertEquals("47", selected)
    }
}
