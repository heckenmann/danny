/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Exercises the layout and bounds shared by spreadsheet import adapters. */
internal class TableImportConversionTest {
    @Test
    fun `sheet conversion preserves the first row and blank coordinates`() {
        val converted =
            TableImportConversion.sheet(
                "Imported",
                3,
                listOf(listOf("Äpfel", "", "茶"), emptyList(), listOf("0")),
            )

        assertEquals(listOf("Column 1", "Column 2", "Column 3"), converted.columns.map(TableColumn::name))
        assertEquals(listOf(listOf("Äpfel", "", "茶"), listOf("", "", ""), listOf("0", "", "")), converted.rows)
    }

    @Test
    fun `native import changes only the display name and rejects malformed documents`() {
        val original = TableDocument("Source", listOf(TableColumn("Amount", "number")), listOf(listOf("1")))
        val bytes = TableDocumentCodec.encode(original)

        assertEquals(original.copy(name = "Imported"), TableImportConversion.native("Imported", bytes))
        assertEquals(original, TableDocumentCodec.decode(bytes))
        assertFailsWith<IllegalArgumentException> { TableImportConversion.native("Imported", "invalid".encodeToByteArray()) }
    }

    @Test
    fun `sheet conversion rejects oversized or inconsistent grids instead of truncating`() {
        // Blank cells still count against the expanded rectangular output limit.
        val wide = TableDocumentCodec.MAX_COLUMNS
        assertFailsWith<IllegalArgumentException> { TableImportConversion.sheet("Imported", wide, List(1_000) { emptyList() }) }
        assertFailsWith<IllegalArgumentException> { TableImportConversion.sheet("Imported", wide + 1, emptyList()) }
        assertFailsWith<IllegalArgumentException> { TableImportConversion.sheet("Imported", 1, listOf(listOf("a", "b"))) }
        assertFailsWith<IllegalArgumentException> { TableImportConversion.sheet("Imported", 1, listOf(listOf("x".repeat(16_385)))) }
    }
}
