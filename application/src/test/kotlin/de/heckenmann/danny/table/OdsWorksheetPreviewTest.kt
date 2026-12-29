/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OdsWorksheetPreviewTest {
    @Test
    fun `reads the requested sheet and distinguishes cached formulas from editable values`() {
        val inventory = OdsWorksheetPreview.read(fixture(), null)
        assertEquals(listOf("Inventory", "Reference"), inventory.sheets)
        assertEquals("Inventory", inventory.selectedSheet)
        val cells = inventory.cells.associateBy { it.row to it.column }
        assertEquals("7", cells.getValue(1 to 1).display)
        assertTrue(cells.getValue(1 to 1).editable)
        assertEquals("14", cells.getValue(1 to 2).display)
        assertTrue(cells.getValue(1 to 2).formula)
        assertFalse(cells.getValue(1 to 2).editable)
        assertEquals(
            "Keep this sheet",
            OdsWorksheetPreview
                .read(fixture(), "Reference")
                .cells
                .single()
                .display,
        )
        assertFailsWith<IllegalArgumentException> { OdsWorksheetPreview.read(fixture(), "Missing") }
    }

    @Test
    fun `window filtering preserves the source coordinates`() {
        val window = OdsWorksheetPreview.read(fixture(), "Inventory", rowOffset = 1, columnOffset = 1)
        assertTrue(window.cells.all { it.row >= 1 && it.column >= 1 })
        assertEquals("7", window.cells.single { it.row == 1 && it.column == 1 }.display)
        assertFailsWith<IllegalArgumentException> { OdsWorksheetPreview.read(fixture(), "Inventory", rowOffset = Int.MAX_VALUE) }
    }

    private fun fixture(): ByteArray = checkNotNull(javaClass.getResourceAsStream("/fixtures/ods/inventory.ods")).use { it.readBytes() }
}
