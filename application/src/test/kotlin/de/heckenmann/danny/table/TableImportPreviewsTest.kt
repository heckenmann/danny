/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TableImportPreviewsTest {
    private val document = TableDocument("Source", listOf(TableColumn("Label")), List(9) { listOf("ü".repeat(200)) })

    @Test
    fun `preview is bounded and owner only while confirm saves the full selected data once`() {
        val previews = TableImportPreviews()
        var verified = false
        val id = previews.open("owner", document) { verified = true }
        assertFailsWith<IllegalStateException> { previews.inspect("other", id) }
        assertFailsWith<IllegalStateException> { previews.cancel("other", id) }
        val sample = previews.inspect("owner", id)
        assertEquals(9, sample.rows)
        assertEquals(8, sample.cells.size)
        assertEquals(
            160,
            sample.cells
                .first()
                .single()
                .length,
        )
        assertEquals(
            document.copy(name = "Imported"),
            previews.confirm("owner", id, "Imported") {
                assertEquals(true, verified)
                it
            },
        )
        assertFailsWith<IllegalStateException> { previews.confirm("owner", id, "Replay") { error("Repeated publication") } }
    }

    @Test
    fun `invalid names leave the preview available for correction`() {
        val previews = TableImportPreviews()
        val id = previews.open("owner", document) {}
        assertFailsWith<IllegalArgumentException> { previews.confirm("owner", id, "bad/name") { error("Invalid publication") } }
        assertEquals(document.copy(name = "Imported"), previews.confirm("owner", id, "Imported") { it })
    }

    @Test
    fun `cancel and expiry release capacity and never publish`() {
        var clock = 0L
        val previews = TableImportPreviews(maximumEntries = 1, lifetimeNanos = 5, nowNanos = { clock })
        val cancelled = previews.open("owner", document) {}
        assertFailsWith<IllegalStateException> { previews.open("owner", document) {} }
        previews.cancel("owner", cancelled)
        val expired = previews.open("owner", document) {}
        clock = 5
        assertFailsWith<IllegalStateException> { previews.confirm("owner", expired, "Late") { error("Expired publication") } }
        previews.open("owner", document) {}
    }

    @Test
    fun `source is revalidated before creating a table`() {
        val previews = TableImportPreviews()
        val id = previews.open("owner", document) { throw IllegalArgumentException("Source access was revoked") }
        assertFailsWith<IllegalArgumentException> { previews.confirm("owner", id, "Imported") { error("Revoked publication") } }
        assertFailsWith<IllegalStateException> { previews.inspect("owner", id) }
    }
}
