/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

@file:Suppress("ktlint:standard:no-wildcard-imports")

package de.heckenmann.danny.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import de.heckenmann.danny.protocol.ThemeMode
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
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit tests for [dannyLightColorScheme], [dannyDarkColorScheme],
 * [isSystemInDarkTheme], and [dannyTypography].
 */
class ComposeWorkspaceThemeTest {
    @Test
    fun `light and dark baseline schemes expose different surface colors`() {
        val light = dannyLightColorScheme()
        val dark = dannyDarkColorScheme()

        assertNotEquals(light.surface, dark.surface)
        assertNotEquals(light.background, dark.background)
    }

    @Test
    fun `baseline schemes define primary, onPrimary and error roles`() {
        val light = dannyLightColorScheme()
        val dark = dannyDarkColorScheme()

        assertNotEquals(Color.Unspecified, light.primary)
        assertNotEquals(Color.Unspecified, light.onPrimary)
        assertNotEquals(Color.Unspecified, light.error)
        assertNotEquals(Color.Unspecified, dark.primary)
        assertNotEquals(Color.Unspecified, dark.onPrimary)
        assertNotEquals(Color.Unspecified, dark.error)
    }

    @Test
    fun `isSystemInDarkTheme resolves explicit modes`() {
        for (systemDark in listOf(false, true)) {
            assertFalse(resolveDarkTheme(ThemeMode.LIGHT, systemDark))
            assertTrue(resolveDarkTheme(ThemeMode.DARK, systemDark))
        }
    }

    @Test
    fun `system mode preserves platform appearance including light fallback`() {
        assertFalse(resolveDarkTheme(ThemeMode.SYSTEM, false))
        assertTrue(resolveDarkTheme(ThemeMode.SYSTEM, true))
    }

    @Test
    fun `typography scales font sizes relative to default`() {
        val typography = dannyTypography(28)

        // 28 is clamped to 24 -> scale = 24 / 14
        val body = typography.bodyLarge.fontSize
        val default = Typography().bodyLarge.fontSize
        assertTrue(body.value > default.value)
        val scale = 24f / 14f
        assertEquals(Typography().bodyLarge.lineHeight.value * scale, typography.bodyLarge.lineHeight.value)
        assertEquals(Typography().bodyLarge.letterSpacing.value * scale, typography.bodyLarge.letterSpacing.value)
    }

    @Test
    fun `typography handles minimum font size`() {
        val typography = dannyTypography(1)

        val body = typography.bodyLarge.fontSize
        val default = Typography().bodyLarge.fontSize
        // scale = 10 / 14 -> smaller than default
        assertTrue(body.value < default.value)
    }
}
