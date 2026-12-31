/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.office.requireWorksheetSize
import org.odftoolkit.odfdom.doc.table.OdfTable
import org.w3c.dom.Element
import org.w3c.dom.Node

/** Applies the Tables panel bounds before ODFDOM's Int grid counters can overflow. */
internal object OdsSpreadsheetGridBounds {
    fun rowCount(
        sheet: OdfTable,
        limit: Int = TableDocumentCodec.MAX_ROWS,
    ): Int {
        var rowCount = 0L
        val worksheet = sheet.odfElement
        for (index in 0 until worksheet.childNodes.length) {
            val child = worksheet.childNodes.item(index)
            when {
                child.isTableElement("table-row") ->
                    rowCount += repeatedCount(child as Element, "number-rows-repeated", limit)
                child.isTableElement("table-row-group") || child.isTableElement("table-rows") ->
                    throw IllegalArgumentException("Grouped worksheet rows are unsupported. Ungroup the rows before opening this document.")
                child.isTableElement("table-header-rows") -> {
                    for (headerIndex in 0 until child.childNodes.length) {
                        val headerRow = child.childNodes.item(headerIndex)
                        if (headerRow.isTableElement("table-row")) {
                            rowCount += repeatedCount(headerRow as Element, "number-rows-repeated", limit)
                        }
                    }
                }
            }
            requireWorksheetSize(rowCount <= limit) {
                "The selected worksheet exceeds the Tables panel limit of $limit rows."
            }
        }
        return rowCount.toInt()
    }

    fun columnCount(
        sheet: OdfTable,
        limit: Int = TableDocumentCodec.MAX_COLUMNS,
        inferFromRows: Boolean = false,
    ): Int {
        var columnCount = 0L
        val worksheet = sheet.odfElement
        for (index in 0 until worksheet.childNodes.length) {
            val child = worksheet.childNodes.item(index)
            if (child.isTableElement("table-row")) break
            if (child.isTableElement("table-column")) {
                columnCount += repeatedCount(child as Element, "number-columns-repeated", limit)
            } else if (child is Element) {
                columnCount += countColumns(child, limit)
            }
            requireWorksheetSize(columnCount <= limit) {
                "The selected worksheet exceeds the Tables panel limit of $limit columns."
            }
        }
        val rowWidth = maxRowWidth(worksheet, limit)
        // In-place edits must preserve the declared grid. Only imports can widen the copy.
        require(inferFromRows || rowWidth <= columnCount) {
            "Worksheet cells extend beyond the declared columns. Import a copy instead of editing in place."
        }
        return maxOf(columnCount, rowWidth).toInt()
    }

    private fun maxRowWidth(
        node: Node,
        limit: Int,
    ): Long {
        if (node.isTableElement("table-row")) return rowWidth(node as Element, limit)
        if (!node.isTableElement("table") &&
            !node.isTableElement("table-header-rows") &&
            !node.isTableElement("table-row-group") &&
            !node.isTableElement("table-rows")
        ) {
            return 0
        }
        var maximum = 0L
        for (index in 0 until node.childNodes.length) {
            maximum = maxOf(maximum, maxRowWidth(node.childNodes.item(index), limit))
        }
        return maximum
    }

    private fun rowWidth(
        row: Element,
        limit: Int,
    ): Long {
        var width = 0L
        var position = 0L
        for (index in 0 until row.childNodes.length) {
            val child = row.childNodes.item(index)
            if (child.isTableElement("table-cell") || child.isTableElement("covered-table-cell")) {
                val cell = child as Element
                val repeated = repeatedCount(cell, "number-columns-repeated", limit)
                val span = repeatedCount(cell, "number-columns-spanned", limit)
                position += repeated
                width = maxOf(width, position + span - 1)
                requireWorksheetSize(width <= limit) {
                    "The selected worksheet exceeds the Tables panel limit of $limit columns."
                }
            }
        }
        return width
    }

    private fun countColumns(
        container: Element,
        limit: Int,
    ): Long {
        var count = 0L
        for (index in 0 until container.childNodes.length) {
            val child = container.childNodes.item(index)
            if (child.isTableElement("table-column")) {
                count += repeatedCount(child as Element, "number-columns-repeated", limit)
                requireWorksheetSize(count <= limit) {
                    "The selected worksheet exceeds the Tables panel limit of $limit columns."
                }
            } else if (child is Element && !child.isTableElement("table-row")) {
                count += countColumns(child, limit)
                requireWorksheetSize(count <= limit) {
                    "The selected worksheet exceeds the Tables panel limit of $limit columns."
                }
            }
        }
        return count
    }

    private fun repeatedCount(
        element: Element,
        attribute: String,
        limit: Int,
    ): Long {
        val raw = element.getAttributeNS(ODF_TABLE_NAMESPACE, attribute)
        val count = if (raw.isBlank()) 1L else raw.toLongOrNull() ?: 0L
        requireWorksheetSize(count in 1..limit.toLong()) {
            "The selected worksheet exceeds the Tables panel limit of $limit ${if (attribute == "number-rows-repeated") "rows" else "columns"}."
        }
        return count
    }

    private fun Node.isTableElement(localName: String): Boolean =
        this is Element && namespaceURI == ODF_TABLE_NAMESPACE && this.localName == localName

    private const val ODF_TABLE_NAMESPACE = "urn:oasis:names:tc:opendocument:xmlns:table:1.0"
}
