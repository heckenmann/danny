/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import org.apache.commons.logging.LogFactory
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.io.RandomAccessReadBuffer
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Path

/** Synthesizes bounded attachment PDFs and disposable subprocess input for catalog tests. */
internal object PdfAttachmentCatalogFixture {
    fun launchWorker(snapshot: Path): Process {
        val classpath =
            listOf(
                PdfAttachmentWorker::class.java,
                Loader::class.java,
                RandomAccessReadBuffer::class.java,
                LogFactory::class.java,
                Unit::class.java,
            ).map {
                Path
                    .of(
                        it.protectionDomain.codeSource.location
                            .toURI(),
                    ).toString()
            }.distinct()
                .joinToString(File.pathSeparator)
        val java =
            ProcessHandle.current().info().command().orElseGet {
                Path.of(System.getProperty("java.home"), "bin", "java").toString()
            }
        return ProcessBuilder(java, "-Xmx96m", "-cp", classpath, PdfAttachmentWorker::class.java.name, snapshot.toString())
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
    }

    fun createPdf(attachments: (PDDocument) -> Map<String, PDComplexFileSpecification>): ByteArray =
        PDDocument().use { document ->
            document.addPage(PDPage())
            val names = PDDocumentNameDictionary(document.documentCatalog)
            names.embeddedFiles = PDEmbeddedFilesNameTreeNode().apply { setNames(attachments(document)) }
            document.documentCatalog.names = names
            ByteArrayOutputStream().also(document::save).toByteArray()
        }

    fun file(
        document: PDDocument,
        name: String,
        bytes: ByteArray,
        filter: COSName? = null,
    ): PDComplexFileSpecification =
        PDComplexFileSpecification().apply {
            file = name
            embeddedFile = PDEmbeddedFile(document, bytes.inputStream(), filter)
        }
}
