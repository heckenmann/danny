/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import org.odftoolkit.odfdom.doc.table.OdfTable
import org.w3c.dom.Element
import org.w3c.dom.Node

/** Applies the Tables panel bounds before ODFDOM's Int grid counters can overflow. */
internal object OdsSpreadsheetGridBounds {
    fun rowCount(sheet: OdfTable): Int {
        var rowCount = 0L
        val worksheet = sheet.odfElement
        for (index in 0 until worksheet.childNodes.length) {
            val child = worksheet.childNodes.item(index)
            when {
                child.isTableElement("table-row") ->
                    rowCount += repeatedCount(child as Element, "number-rows-repeated", TableDocumentCodec.MAX_ROWS)
                child.isTableElement("table-header-rows") -> {
                    for (headerIndex in 0 until child.childNodes.length) {
                        val headerRow = child.childNodes.item(headerIndex)
                        if (headerRow.isTableElement("table-row")) {
                            rowCount += repeatedCount(headerRow as Element, "number-rows-repeated", TableDocumentCodec.MAX_ROWS)
                        }
                    }
                }
            }
            require(rowCount <= TableDocumentCodec.MAX_ROWS) {
                "The first worksheet exceeds the Tables panel limit of ${TableDocumentCodec.MAX_ROWS} rows."
            }
        }
        return rowCount.toInt()
    }

    fun columnCount(sheet: OdfTable): Int {
        var columnCount = 0L
        val worksheet = sheet.odfElement
        for (index in 0 until worksheet.childNodes.length) {
            val child = worksheet.childNodes.item(index)
            if (child.isTableElement("table-row")) break
            if (child.isTableElement("table-column")) {
                columnCount += repeatedCount(child as Element, "number-columns-repeated", TableDocumentCodec.MAX_COLUMNS)
            } else if (child is Element) {
                columnCount += countColumns(child)
            }
            require(columnCount <= TableDocumentCodec.MAX_COLUMNS) {
                "The first worksheet exceeds the Tables panel limit of ${TableDocumentCodec.MAX_COLUMNS} columns."
            }
        }
        return columnCount.toInt()
    }

    private fun countColumns(container: Element): Long {
        var count = 0L
        for (index in 0 until container.childNodes.length) {
            val child = container.childNodes.item(index)
            if (child.isTableElement("table-column")) {
                count += repeatedCount(child as Element, "number-columns-repeated", TableDocumentCodec.MAX_COLUMNS)
                require(count <= TableDocumentCodec.MAX_COLUMNS) {
                    "The first worksheet exceeds the Tables panel limit of ${TableDocumentCodec.MAX_COLUMNS} columns."
                }
            } else if (child is Element && !child.isTableElement("table-row")) {
                count += countColumns(child)
                require(count <= TableDocumentCodec.MAX_COLUMNS) {
                    "The first worksheet exceeds the Tables panel limit of ${TableDocumentCodec.MAX_COLUMNS} columns."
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
        require(count in 1..limit.toLong()) {
            "The first worksheet exceeds the Tables panel limit of $limit ${if (attribute == "number-rows-repeated") "rows" else "columns"}."
        }
        return count
    }

    private fun Node.isTableElement(localName: String): Boolean =
        this is Element && namespaceURI == ODF_TABLE_NAMESPACE && this.localName == localName

    private const val ODF_TABLE_NAMESPACE = "urn:oasis:names:tc:opendocument:xmlns:table:1.0"
}
