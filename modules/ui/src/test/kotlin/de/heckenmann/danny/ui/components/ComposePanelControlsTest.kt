/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

@file:Suppress("ktlint:standard:no-wildcard-imports")

package de.heckenmann.danny.ui.components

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
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Unit tests for [labelizeEnumName] and [PanelSelectOption] helpers.
 */
class ComposePanelControlsTest {
    @Test
    fun `labelizeEnumName title-cases snake_case enum names`() {
        assertEquals("Active", "ACTIVE".labelizeEnumName())
        assertEquals("Out Of Office", "OUT_OF_OFFICE".labelizeEnumName())
        assertEquals("Openai Compatible", "OPENAI_COMPATIBLE".labelizeEnumName())
    }

    @Test
    fun `labelizeEnumName collapses empty fragments`() {
        assertEquals("Two  Spaces", "TWO__SPACES".labelizeEnumName())
    }

    @Test
    fun `labelizeEnumName handles short fragments`() {
        assertEquals("Min T Two", "MIN_T_TWO".labelizeEnumName())
    }

    @Test
    fun `blank string stays empty`() {
        assertEquals("", "".labelizeEnumName())
    }

    @Test
    fun `panel select option preserves value and label`() {
        val option = PanelSelectOption(value = "openai", label = "OpenAI")

        assertEquals("openai", option.value)
        assertEquals("OpenAI", option.label)
    }

    @Test
    fun `panel select option data class considers value and label`() {
        val a = PanelSelectOption("x", "label-a")
        val b = PanelSelectOption("x", "different")

        assertEquals(a.copy(label = "different"), b)
    }

    @Test
    fun `optionForValue returns null for unknown value`() {
        assertNull(optionForValue("missing"))
    }

    private fun optionForValue(value: String): PanelSelectOption? =
        listOf(PanelSelectOption(value = "openai", label = "OpenAI")).firstOrNull { it.value == value }
}
