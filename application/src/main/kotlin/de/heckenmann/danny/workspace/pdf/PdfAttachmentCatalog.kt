/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.cos.COSNull
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile
import java.io.IOException
import java.io.InterruptedIOException
import java.util.ArrayDeque
import java.util.Collections
import java.util.IdentityHashMap
import java.util.zip.InflaterInputStream

/** A bounded display entry, usable only within the immutable document revision it came from. */
internal data class PdfAttachmentInfo(
    /** Zero-based selection valid only while the same immutable PDF revision is open. */
    val selectionIndex: Int,
    /** Informational PDF-provided label. Do not treat it as a destination path or command. */
    val displayName: String,
    /** Whether the selected stream can be decoded under the conservative format policy. */
    val canRead: Boolean,
)

/** Enumerates named and annotated embedded files without decoding attachment data (UC-0000164). */
internal class PdfAttachmentCatalog private constructor(
    private val files: List<Selection>,
) {
    /** Lists display metadata without interpreting any embedded content. */
    fun list(): List<PdfAttachmentInfo> = files.map(Selection::info)

    /** Reads one explicitly selected, bounded attachment; never uses its name as a path. */
    fun read(index: Int): ByteArray {
        val file = files.getOrNull(index) ?: throw IOException("The PDF attachment was not found")
        val stream = file.file.cosObject
        if (!file.info.canRead) throw IOException("This PDF attachment uses an unsupported stream format")
        val output = ByteArray(MAX_ATTACHMENT_BYTES + 1)
        val count =
            stream.createRawInputStream().use { raw ->
                val decoded = if (stream.filters == COSName.FLATE_DECODE) InflaterInputStream(raw) else raw
                decoded.use { input ->
                    var offset = 0
                    while (offset < output.size) {
                        checkInterrupted()
                        val size = input.read(output, offset, minOf(output.size - offset, READ_CHUNK_BYTES))
                        if (size == -1) break
                        if (size == 0) throw IOException("The PDF attachment stream stopped making progress")
                        offset += size
                    }
                    offset
                }
            }
        if (count > MAX_ATTACHMENT_BYTES) throw IOException("The PDF attachment exceeds the supported size")
        return output.copyOf(count)
    }

    /** Binds one public catalog entry to the corresponding stream in the open PDF. */
    private data class Selection(
        /** Safe metadata returned before the caller chooses an attachment. */
        val info: PdfAttachmentInfo,
        /** Stream from the current revision, read only after selection. */
        val file: PDEmbeddedFile,
    )

    companion object {
        const val MAX_ATTACHMENT_BYTES = 8 * 1024 * 1024
        private const val READ_CHUNK_BYTES = 64 * 1024
        private const val MAX_DISPLAY_CHARS = PdfAttachmentFrames.MAX_NAME_CHARS
        private const val MAX_NAME_TREE_NODES = 256
        private const val MAX_NAME_TREE_ENTRIES = PdfAttachmentFrames.MAX_ENTRIES
        private const val MAX_SCANNED_PAGES = 2_048
        private const val MAX_SCANNED_ANNOTATIONS = 4_096
        private val attachmentType = COSName.getPDFName("FileAttachment")

        /** The caller owns the bounded, already open PDF; use before closing that document. */
        fun open(document: PDDocument): PdfAttachmentCatalog {
            val names = document.documentCatalog.cosObject.getDictionaryObject(COSName.NAMES) as? COSDictionary
            val root = names?.getDictionaryObject(COSName.EMBEDDED_FILES) as? COSDictionary
            val catalog = CatalogBuilder()
            if (root != null) scanNames(root, catalog)
            scanAnnotations(document, catalog)
            return PdfAttachmentCatalog(catalog.entries.toList())
        }

        private fun scanNames(
            root: COSDictionary,
            catalog: CatalogBuilder,
        ) {
            val stack = ArrayDeque<COSDictionary>().also { it.add(root) }
            val visited = Collections.newSetFromMap(IdentityHashMap<COSDictionary, Boolean>())
            var entries = 0
            while (stack.isNotEmpty()) {
                checkInterrupted()
                val node = stack.removeFirst()
                if (!visited.add(node) || visited.size > MAX_NAME_TREE_NODES) {
                    throw IOException("The PDF attachment catalog is too complex")
                }
                val named = node.getDictionaryObject(COSName.NAMES) as? COSArray
                if (named != null) {
                    val count = named.size()
                    if (count % 2 != 0 || count / 2 > MAX_NAME_TREE_ENTRIES - entries) {
                        throw IOException("The PDF attachment catalog is too large or malformed")
                    }
                    entries += count / 2
                    for (i in 0 until count step 2) {
                        val spec = named.getObject(i + 1) as? COSDictionary ?: continue
                        catalog.add(spec)
                    }
                }
                enqueueNameChildren(node, stack, visited.size)
            }
        }

        /** Keeps the pending name tree within the same node budget as the visited set. */
        private fun enqueueNameChildren(
            node: COSDictionary,
            stack: ArrayDeque<COSDictionary>,
            visited: Int,
        ) {
            val children = node.getDictionaryObject(COSName.KIDS) as? COSArray ?: return
            if (children.size() > MAX_NAME_TREE_NODES - visited - stack.size) {
                throw IOException("The PDF attachment catalog is too complex")
            }
            for (i in 0 until children.size()) {
                val child = children.getObject(i) as? COSDictionary
                if (child != null) stack.add(child)
            }
        }

        private fun scanAnnotations(
            document: PDDocument,
            catalog: CatalogBuilder,
        ) {
            if (document.numberOfPages > MAX_SCANNED_PAGES) throw IOException("The PDF has too many pages to list attachments")
            var remaining = MAX_SCANNED_ANNOTATIONS
            for ((index, page) in document.pages.withIndex()) {
                checkInterrupted()
                if (index >= MAX_SCANNED_PAGES) throw IOException("The PDF has too many pages to list attachments")
                val annotations = page.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray ?: continue
                if (annotations.size() > remaining) throw IOException("The PDF has too many annotations to list attachments")
                remaining -= annotations.size()
                for (i in 0 until annotations.size()) {
                    val annotation = annotations.getObject(i) as? COSDictionary ?: continue
                    if (annotation.getCOSName(COSName.SUBTYPE) != attachmentType) continue
                    val spec = annotation.getDictionaryObject(COSName.FS) as? COSDictionary ?: continue
                    catalog.add(spec)
                }
            }
        }

        private class CatalogBuilder {
            val entries = mutableListOf<Selection>()
            private val seen = Collections.newSetFromMap(IdentityHashMap<COSDictionary, Boolean>())

            fun add(dictionary: COSDictionary) {
                if (!seen.add(dictionary)) return
                val selected = entry(dictionary, entries.size) ?: return
                if (entries.size >= MAX_NAME_TREE_ENTRIES) throw IOException("The PDF has too many embedded files")
                entries.add(selected)
            }
        }

        private fun entry(
            dictionary: COSDictionary,
            index: Int,
        ): Selection? {
            val spec = PDComplexFileSpecification(dictionary)
            val file = spec.embeddedFileUnicode ?: spec.embeddedFile ?: return null
            val stream = file.cosObject
            val canRead =
                stream.getDictionaryObject(COSName.F) == null &&
                    (stream.filters == null || stream.filters == COSNull.NULL || stream.filters == COSName.FLATE_DECODE) &&
                    stream.getDictionaryObject(COSName.DECODE_PARMS) == null
            val name =
                spec.filename
                    .orEmpty()
                    .take(MAX_DISPLAY_CHARS)
                    .filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
                    .ifBlank { "Attachment ${index + 1}" }
            return Selection(PdfAttachmentInfo(index, name, canRead), file)
        }

        private fun checkInterrupted() {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("PDF attachment read cancelled")
        }
    }
}
