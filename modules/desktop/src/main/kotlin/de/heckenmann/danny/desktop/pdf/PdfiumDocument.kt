/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import de.heckenmann.danny.protocol.MAX_PDF_PAGES
import de.heckenmann.danny.protocol.PdfPageSize
import de.heckenmann.danny.protocol.PdfTileRequest
import java.io.IOException
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.nio.channels.FileChannel
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ

private val address = ValueLayout.ADDRESS
private val cInt = ValueLayout.JAVA_INT
private val cFloat = ValueLayout.JAVA_FLOAT
private val cLong = Linker.nativeLinker().canonicalLayouts().getValue("long")

/** Bindings for the read and render subset of PDFium within the worker. */
internal class PdfiumDocument(
    private val arena: Arena,
    engine: Path,
    source: Path,
) : AutoCloseable {
    // The launcher supplies an absolute path. Avoid a second toRealPath walk inside the isolated worker.
    private val library = SymbolLookup.libraryLookup(engine.toAbsolutePath().toString(), arena)
    private val linker = Linker.nativeLinker()
    private val document: MemorySegment

    init {
        val mapped =
            FileChannel.open(source, READ, NOFOLLOW_LINKS).use { channel ->
                val size = channel.size()
                if (size !in 1..MAX_SOURCE_BYTES) throw IOException("The PDF exceeds the supported size")
                channel.map(FileChannel.MapMode.READ_ONLY, 0, size, arena)
            }
        call("FPDF_InitLibrary", FunctionDescriptor.ofVoid())
        try {
            document =
                pointer(
                    "FPDF_LoadMemDocument64",
                    FunctionDescriptor.of(address, address, ValueLayout.JAVA_LONG, address),
                    mapped,
                    mapped.byteSize(),
                    MemorySegment.NULL,
                )
        } catch (failure: Exception) {
            call("FPDF_DestroyLibrary", FunctionDescriptor.ofVoid())
            throw failure
        }
    }

    /** Returns rotated display dimensions without rendering a page. */
    fun dimensions(): List<PdfPageSize> {
        val size = arena.allocate(2L * cFloat.byteSize(), cFloat.byteAlignment())
        val descriptor = FunctionDescriptor.of(cInt, address, cInt, address)
        return List(pageCount()) { index ->
            val ok = call("FPDF_GetPageSizeByIndexF", descriptor, document, index, size)
            if (ok != 1) throw IOException("PDF page dimensions could not be read")
            PdfPageSize(size.getAtIndex(cFloat, 0), size.getAtIndex(cFloat, 1))
        }
    }

    /** Rasterizes a worker-validated page rectangle without allocating the full page. */
    fun render(tile: PdfTileRequest): ByteArray {
        if (tile.pageIndex >= pageCount()) throw IOException("PDF page does not exist")
        val page = pointer("FPDF_LoadPage", FunctionDescriptor.of(address, address, cInt), document, tile.pageIndex)
        try {
            return pixels(tile, page)
        } finally {
            call("FPDF_ClosePage", FunctionDescriptor.ofVoid(address), page)
        }
    }

    /** Releases native document and library objects before releasing the mapped input. */
    override fun close() {
        try {
            call("FPDF_CloseDocument", FunctionDescriptor.ofVoid(address), document)
        } finally {
            call("FPDF_DestroyLibrary", FunctionDescriptor.ofVoid())
        }
    }

    private fun pageCount(): Int {
        val count = call("FPDF_GetPageCount", FunctionDescriptor.of(cInt, address), document) as Int
        if (count !in 1..MAX_PDF_PAGES) throw IOException("PDF page count is outside the supported range")
        return count
    }

    private fun pixels(
        tile: PdfTileRequest,
        page: MemorySegment,
    ): ByteArray {
        val bitmap = pointer("FPDFBitmap_Create", FunctionDescriptor.of(address, cInt, cInt, cInt), tile.width, tile.height, 0)
        try {
            val white: Number = if (cLong.byteSize() == Int.SIZE_BYTES.toLong()) -1 else 0xffffffffL
            val fill = FunctionDescriptor.of(cInt, address, cInt, cInt, cInt, cInt, cLong)
            if (call("FPDFBitmap_FillRect", fill, bitmap, 0, 0, tile.width, tile.height, white) != 1) {
                throw IOException("PDF tile could not be initialized")
            }
            val render = FunctionDescriptor.ofVoid(address, address, cInt, cInt, cInt, cInt, cInt, cInt)
            call("FPDF_RenderPageBitmap", render, bitmap, page, -tile.left, -tile.top, tile.pageWidth, tile.pageHeight, 0, 0)
            return copyTile(tile, bitmap)
        } finally {
            call("FPDFBitmap_Destroy", FunctionDescriptor.ofVoid(address), bitmap)
        }
    }

    private fun copyTile(
        tile: PdfTileRequest,
        bitmap: MemorySegment,
    ): ByteArray {
        val stride = call("FPDFBitmap_GetStride", FunctionDescriptor.of(cInt, address), bitmap) as Int
        if (stride != tile.byteCount / tile.height) throw IOException("Unexpected PDF tile stride")
        val buffer = pointer("FPDFBitmap_GetBuffer", FunctionDescriptor.of(address, address), bitmap)
        return buffer.reinterpret(tile.byteCount.toLong()).toArray(ValueLayout.JAVA_BYTE)
    }

    private fun pointer(
        name: String,
        signature: FunctionDescriptor,
        vararg args: Any,
    ): MemorySegment {
        val result = call(name, signature, *args) as MemorySegment
        if (result == MemorySegment.NULL) {
            val message =
                if (name == "FPDF_LoadMemDocument64") {
                    "The PDF is corrupt, unsupported, or password protected"
                } else {
                    "PDF rendering did not return valid data"
                }
            throw IOException(message)
        }
        return result
    }

    private fun call(
        name: String,
        signature: FunctionDescriptor,
        vararg args: Any,
    ): Any? = linker.downcallHandle(library.findOrThrow(name), signature).invokeWithArguments(*args)

    private companion object {
        const val MAX_SOURCE_BYTES = 32L * 1024 * 1024
    }
}
