/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.office.requireWorksheetSize
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamReader

/** Reads literal cell display data without formula evaluation or modifying the ODS package. */
internal object OdsCellPreviewReader {
    fun readCell(
        reader: XMLStreamReader,
        strictImport: Boolean,
    ): Triple<String, Boolean, Boolean> {
        val formula = !reader.getAttributeValue(TABLE, "formula").isNullOrEmpty()
        val valueType = reader.getAttributeValue(OFFICE, "value-type")
        val plainCell = reader.namespaceURI == TABLE && reader.localName == "table-cell"
        val stored = reader.storedValue(valueType, strictImport)
        val text = StringBuilder()
        var plain = true
        while (reader.nextTag() == XMLStreamConstants.START_ELEMENT) {
            if (reader.namespaceURI == TEXT && reader.localName == "p") {
                if (text.isNotEmpty()) {
                    requireWorksheetSize(!strictImport || text.length < MAX_CELL_TEXT) { "ODS cell text exceeds the import limit." }
                    if (text.length < MAX_CELL_TEXT) text.append('\n')
                }
                if (!readParagraph(reader, text, strictImport)) plain = false
            } else {
                plain = false
                reader.skipElement()
            }
        }
        val display = text.toString().ifEmpty { stored.orEmpty() }
        requireWorksheetSize(!strictImport || display.length <= MAX_CELL_TEXT) { "ODS cell text exceeds the import limit." }
        val editable = !formula && plainCell && plain && valueType.orEmpty() in editableTypes
        return Triple(display.take(MAX_CELL_TEXT), formula, editable)
    }

    private fun readParagraph(
        reader: XMLStreamReader,
        text: StringBuilder,
        strictImport: Boolean,
    ): Boolean {
        var depth = 1
        var plain = true
        while (depth > 0) {
            when (reader.next()) {
                XMLStreamConstants.START_ELEMENT -> {
                    depth += 1
                    plain = false
                    if (strictImport && reader.namespaceURI == TEXT) appendInlineWhitespace(reader, text)
                }
                XMLStreamConstants.END_ELEMENT -> depth -= 1
                XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> {
                    requireWorksheetSize(!strictImport || reader.textLength <= MAX_CELL_TEXT - text.length) {
                        "ODS cell text exceeds the import limit."
                    }
                    val length = minOf(reader.textLength, MAX_CELL_TEXT - text.length)
                    if (length > 0) text.append(reader.textCharacters, reader.textStart, length)
                }
            }
        }
        return plain
    }

    private fun XMLStreamReader.storedValue(
        type: String?,
        strict: Boolean,
    ): String? {
        val attribute =
            if (strict) {
                when (type) {
                    "boolean" -> "boolean-value"
                    "date" -> "date-value"
                    "time" -> "time-value"
                    "string" -> "string-value"
                    else -> "value"
                }
            } else {
                "value"
            }
        return getAttributeValue(OFFICE, attribute)
    }

    private fun appendInlineWhitespace(
        reader: XMLStreamReader,
        text: StringBuilder,
    ) {
        when (reader.localName) {
            "s" -> {
                val raw = reader.getAttributeValue(TEXT, "c")
                val count = if (raw == null) 1 else requireNotNull(raw.toIntOrNull())
                require(count > 0) { "Invalid ODS whitespace count." }
                requireWorksheetSize(count <= MAX_CELL_TEXT - text.length) { "ODS cell spaces exceed the import limit." }
                repeat(count) { text.append(' ') }
            }
            "tab", "line-break" -> {
                requireWorksheetSize(text.length < MAX_CELL_TEXT) { "ODS cell text exceeds the import limit." }
                text.append(if (reader.localName == "tab") '\t' else '\n')
            }
        }
    }

    private const val TABLE = "urn:oasis:names:tc:opendocument:xmlns:table:1.0"
    private const val OFFICE = "urn:oasis:names:tc:opendocument:xmlns:office:1.0"
    private const val TEXT = "urn:oasis:names:tc:opendocument:xmlns:text:1.0"
    private const val MAX_CELL_TEXT = 1024
    private val editableTypes = setOf("", "float", "string")
}

internal fun XMLStreamReader.skipElement() {
    var depth = 1
    while (depth > 0) {
        when (next()) {
            XMLStreamConstants.START_ELEMENT -> depth += 1
            XMLStreamConstants.END_ELEMENT -> depth -= 1
        }
    }
}
