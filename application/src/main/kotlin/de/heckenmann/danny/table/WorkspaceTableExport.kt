/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

/** Exports a workspace table using plain text, without evaluating cell content. */
internal object WorkspaceTableExport {
    private const val MAX_OUTPUT_CHARS = 256 * 1024
    private const val MAX_FILE_CHARS = 8 * 1024 * 1024

    /** Renders all rows as CSV or Markdown, rejecting output too large for a tool reply. */
    fun render(
        table: TableDocument,
        format: String,
    ): String = renderBounded(table, format, MAX_OUTPUT_CHARS)

    /** Allows larger workspace files without raising the text tool response limit. */
    fun renderFile(
        table: TableDocument,
        format: String,
    ): ByteArray = renderBounded(table, format, MAX_FILE_CHARS).encodeToByteArray()

    private fun renderBounded(
        table: TableDocument,
        format: String,
        maxChars: Int,
    ): String {
        require(table.columns.isNotEmpty()) { "Add a column before exporting the table." }
        val header = table.columns.map(TableColumn::name)
        val rows = sequenceOf(header) + table.rows.asSequence()
        return when (format) {
            "csv" -> boundedLines(rows.map { row -> row.joinToString(",", transform = ::csvCell) }, "\r\n", maxChars)
            "markdown" -> {
                val separator = List(header.size) { "---" }
                val documents = sequenceOf(header, separator) + table.rows.asSequence()
                boundedLines(documents.map(::markdownRow), "\n", maxChars)
            }
            else -> throw IllegalArgumentException("Export format must be csv or markdown.")
        }
    }

    private fun boundedLines(
        lines: Sequence<String>,
        delimiter: String,
        maxChars: Int,
    ): String =
        buildString {
            lines.forEach { line ->
                require(length + line.length + delimiter.length <= maxChars) { "Table export exceeds its output limit." }
                append(line)
                append(delimiter)
            }
        }

    private fun csvCell(cell: String): String {
        // CSV exported for spreadsheets must not turn a data cell into an executable formula.
        val firstSignificant = cell.trimStart().firstOrNull()
        val literal = if (firstSignificant in FORMULA_PREFIXES || cell.startsWith('\t') || cell.startsWith('\r')) "'$cell" else cell
        return "\"" + literal.replace("\"", "\"\"") + "\""
    }

    private fun markdownRow(row: List<String>): String =
        row.joinToString(" | ", prefix = "| ", postfix = " |") { text ->
            text
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\\", "\\\\")
                .replace("|", "\\|")
                .replace("`", "\\`")
                .replace("*", "\\*")
                .replace("_", "\\_")
                .replace("[", "\\[")
                .replace("]", "\\]")
                .replace("!", "\\!")
                .replace("\n", "<br>")
        }

    private val FORMULA_PREFIXES = setOf('=', '+', '-', '@', '＝', '＋', '－', '＠')
}
