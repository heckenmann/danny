/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.office.SpreadsheetWorksheetLimitException
import de.heckenmann.danny.protocol.isWorkspaceTableName
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Holds the exact selected table temporarily. The caller supplies the authenticated owner. */
internal class TableImportPreviews(
    private val maximumEntries: Int = 8,
    private val lifetimeNanos: Long = TimeUnit.MINUTES.toNanos(2),
    private val nowNanos: () -> Long = System::nanoTime,
) {
    private val entries = mutableMapOf<String, Entry>()

    init {
        require(maximumEntries > 0 && lifetimeNanos > 0)
    }

    fun open(
        owner: String,
        document: TableDocument,
        verifySource: () -> Unit,
    ): String = store(Entry(owner, TableDocumentCodec.encode(document), nowNanos(), verifySource))

    /** Keep a private workbook snapshot only up to the same cap as native source bytes. */
    fun openWorkbook(
        owner: String,
        bytes: ByteArray,
        verifySource: () -> Unit,
    ): String {
        require(bytes.size in 1..TableDocumentCodec.MAX_BYTES)
        val snapshot = bytes.copyOf()
        val workbook = ImportedWorkbook(snapshot, SpreadsheetImportFormat.detect(snapshot))
        val initial =
            try {
                workbook.read(null)
            } catch (failure: SpreadsheetWorksheetLimitException) {
                val choices = workbook.format.sheetNames(workbook.bytes)
                if (choices.size <= 1) throw failure
                val picker =
                    TableImportSheets(
                        choices,
                        null,
                        listOf("The first worksheet exceeds the import limits. Choose another worksheet."),
                    )
                return store(Entry(owner, null, nowNanos(), verifySource, workbook, picker))
            }
        return store(Entry(owner, TableDocumentCodec.encode(initial.table), nowNanos(), verifySource, workbook, initial.metadata()))
    }

    /** Replaces the old preview after successful selection without extending its original lifetime. */
    fun selectSheet(
        owner: String,
        id: String,
        name: String,
    ): String {
        val entry = synchronized(this) { requireEntry(owner, id) }
        val workbook = requireNotNull(entry.workbook) { "This table has no selectable worksheets." }
        require(name in requireNotNull(entry.sheet).names) { "Spreadsheet sheet not found." }
        entry.verifySource()
        val selection = workbook.read(name)
        val refreshed = entry.copy(bytes = TableDocumentCodec.encode(selection.table), sheet = selection.metadata())
        synchronized(this) {
            check(requireEntry(owner, id) === entry) { "Table import preview is unavailable." }
            entries.remove(id)
            return store(refreshed)
        }
    }

    @Synchronized
    private fun store(entry: Entry): String {
        require(entry.owner.isNotBlank())
        reapExpired()
        check(entries.size < maximumEntries) { "Too many active table import previews." }
        val id = UUID.randomUUID().toString()
        entries[id] = entry
        return id
    }

    private fun SpreadsheetImportSelection.metadata(): TableImportSheets = TableImportSheets(sheets, selectedSheet, warnings)

    fun inspect(
        owner: String,
        id: String,
    ): TableImportSample {
        val entry = synchronized(this) { requireEntry(owner, id) }
        entry.verifySource()
        val document =
            entry.bytes?.let(TableDocumentCodec::decode)
                ?: return TableImportSample(0, 0, emptyList(), emptyList(), entry.sheet)
        return TableImportSample(
            document.rows.size,
            document.columns.size,
            document.columns.take(SAMPLE_COLUMNS).map { sampleText(it.name) },
            document.rows.take(SAMPLE_ROWS).map { row -> row.take(SAMPLE_COLUMNS).map { sampleText(it) } },
            entry.sheet,
        )
    }

    /** Claims the preview before any final write, so concurrent or replayed confirmations cannot publish twice. */
    fun <T> confirm(
        owner: String,
        id: String,
        name: String,
        create: (TableDocument) -> T,
    ): T {
        require(isWorkspaceTableName(name)) { "Table name is invalid." }
        val entry =
            synchronized(this) {
                requireEntry(owner, id).also {
                    requireNotNull(it.bytes) { "Choose a supported worksheet before creating a copy." }
                    entries.remove(id)
                }
            }
        val renamed = TableImportConversion.native(name, checkNotNull(entry.bytes))
        entry.verifySource()
        return create(renamed)
    }

    @Synchronized
    fun cancel(
        owner: String,
        id: String,
    ) {
        requireEntry(owner, id)
        entries.remove(id)
    }

    @Synchronized
    fun reapExpired() {
        val now = nowNanos()
        entries.values.removeIf { now - it.opened >= lifetimeNanos }
    }

    private fun sampleText(value: String): String =
        if (value.length <= SAMPLE_TEXT) value else value.take(SAMPLE_TEXT - if (value[SAMPLE_TEXT - 1].isHighSurrogate()) 1 else 0)

    private fun requireEntry(
        owner: String,
        id: String,
    ): Entry {
        reapExpired()
        return checkNotNull(entries[id]?.takeIf { it.owner == owner }) { "Table import preview is unavailable." }
    }

    /** One in-memory preview lease. */
    private data class Entry(
        /** Server-assigned owner of the lease. */
        val owner: String,
        /** Validated native bytes, absent before choosing a supported worksheet. */
        val bytes: ByteArray?,
        /** Original lease creation time in monotonic nanoseconds. */
        val opened: Long,
        /** Rechecks source authorization and revision before use. */
        val verifySource: () -> Unit,
        /** Private bounded snapshot for worksheet selection. */
        val workbook: ImportedWorkbook? = null,
        /** Worksheet metadata associated with this lease. */
        val sheet: TableImportSheets? = null,
    )

    /** Retains a private workbook without rereading arbitrary input paths. */
    private data class ImportedWorkbook(
        /** Bounded copy of the validated source package. */
        val bytes: ByteArray,
        /** Reader kind detected from the package. */
        val format: SpreadsheetImportFormat,
    ) {
        fun read(sheet: String?): SpreadsheetImportSelection = format.read(bytes, sheet)
    }

    private companion object {
        const val SAMPLE_COLUMNS = 8
        const val SAMPLE_ROWS = 8
        const val SAMPLE_TEXT = 160
    }
}

/** Data shown before creating a managed table copy. */
internal data class TableImportSample(
    /** Number of data rows in the selected table. */
    val rows: Int,
    /** Number of columns in the selected table. */
    val columns: Int,
    /** Bounded sample of column names. */
    val headers: List<String>,
    /** Bounded sample of displayed literal values. */
    val cells: List<List<String>>,
    /** Worksheet selection and conversion warnings, if applicable. */
    val sheets: TableImportSheets? = null,
)

/** Only the selected sheet's import warnings accompany its preview. */
internal data class TableImportSheets(
    /** Sheet names in document order. */
    val names: List<String>,
    /** Name of the selected sheet. */
    val selected: String?,
    /** Explicit limitations for this conversion. */
    val warnings: List<String>,
)
