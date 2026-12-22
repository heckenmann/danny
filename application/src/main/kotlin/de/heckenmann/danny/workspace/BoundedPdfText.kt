/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.text.PDFTextStripper
import java.io.IOException
import java.io.InterruptedIOException
import java.io.Writer
import java.util.Objects

/** Stops PDFBox as soon as the requested text prefix reaches its output budget. */
internal fun PDDocument.readTextPrefix(
    maximumChars: Int,
    page: Int? = null,
): String {
    require(maximumChars > 0) { "PDF text budget must be positive" }
    val stripper =
        PDFTextStripper().apply {
            if (page != null) {
                require(page in 1..numberOfPages) { "PDF page is out of range" }
                startPage = page
                endPage = page
            }
        }
    if (Thread.currentThread().isInterrupted) throw InterruptedIOException("PDF extraction cancelled.")
    val prefix = PdfPrefixWriter(maximumChars)
    try {
        stripper.writeText(this, prefix)
    } catch (_: PdfPrefixComplete) {
        // The output budget is an expected boundary, not a document read error.
    }
    return prefix.result()
}

private class PdfPrefixComplete : IOException()

private class PdfPrefixWriter(
    private val maximumChars: Int,
) : Writer() {
    private val prefix = StringBuilder(minOf(maximumChars, 4_096))

    override fun write(
        cbuf: CharArray,
        off: Int,
        len: Int,
    ) {
        Objects.checkFromIndexSize(off, len, cbuf.size)
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("PDF extraction cancelled.")
        val end = off + len
        var start = off
        if (prefix.isEmpty()) {
            while (start < end && cbuf[start].isWhitespace()) start++
        }
        prefix.append(cbuf, start, minOf(end - start, maximumChars - prefix.length))
        if (prefix.length == maximumChars) throw PdfPrefixComplete()
    }

    override fun write(
        str: String,
        off: Int,
        len: Int,
    ) {
        Objects.checkFromIndexSize(off, len, str.length)
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("PDF extraction cancelled.")
        val end = off + len
        var start = off
        if (prefix.isEmpty()) {
            while (start < end && str[start].isWhitespace()) start++
        }
        prefix.append(str, start, start + minOf(end - start, maximumChars - prefix.length))
        if (prefix.length == maximumChars) throw PdfPrefixComplete()
    }

    override fun flush() = Unit

    override fun close() = Unit

    fun result(): String = prefix.toString().trimEnd { it.isWhitespace() || it.isHighSurrogate() }
}
