/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import java.io.ByteArrayInputStream
import javax.xml.XMLConstants
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamException
import javax.xml.stream.XMLStreamReader

/** Confirms that a bounded archive is an unencrypted ODS package before opening it as a workbook. */
internal object OdsPackagePreflight {
    private const val MIME_ENTRY = "mimetype"
    private const val MANIFEST_ENTRY = "META-INF/manifest.xml"
    private const val CONTENT_ENTRY = "content.xml"
    private const val ODS_MIME = "application/vnd.oasis.opendocument.spreadsheet"
    private const val MANIFEST_NS = "urn:oasis:names:tc:opendocument:xmlns:manifest:1.0"
    private const val OFFICE_NS = "urn:oasis:names:tc:opendocument:xmlns:office:1.0"
    private const val RDF_NS = "http://www.w3.org/1999/02/22-rdf-syntax-ns#"
    private const val MAX_SIDE_XML_BYTES = 2L * 1024 * 1024
    private const val MAX_XML_DEPTH = 96
    private const val MAX_XML_ELEMENTS = 200_000
    private const val MAX_XML_ATTRIBUTES = 128
    private const val MAX_MANIFEST_ENTRIES = 512
    private const val INVALID_TYPE = "The selected file is not a supported OpenDocument spreadsheet."
    private const val INVALID_MANIFEST = "Invalid or unsupported spreadsheet manifest."

    private const val INVALID_CONTENT = "Invalid or unsupported spreadsheet content."

    private val sideRoots =
        mapOf(
            "styles.xml" to (OFFICE_NS to "document-styles"),
            "meta.xml" to (OFFICE_NS to "document-meta"),
            "settings.xml" to (OFFICE_NS to "document-settings"),
            "manifest.rdf" to (RDF_NS to "RDF"),
        )

    fun verify(bytes: ByteArray) {
        checkedContent(bytes)
    }

    fun <T> readContent(
        bytes: ByteArray,
        read: (XMLStreamReader) -> T,
    ): T = readXml(checkedContent(bytes), INVALID_CONTENT, read)

    private fun checkedContent(bytes: ByteArray): ByteArray {
        val metadata =
            OdsZipContents.verify(
                bytes,
                captureLimits =
                    mapOf(
                        MIME_ENTRY to 128L,
                        MANIFEST_ENTRY to 128L * 1024,
                        CONTENT_ENTRY to 8L * 1024 * 1024,
                    ) + sideRoots.mapValues { MAX_SIDE_XML_BYTES },
                requiredFiles = setOf(MIME_ENTRY, MANIFEST_ENTRY, CONTENT_ENTRY),
                inspectEntry = ::checkPackagePart,
            )
        require(metadata.getValue(MIME_ENTRY).contentEquals(ODS_MIME.toByteArray(Charsets.US_ASCII))) {
            INVALID_TYPE
        }
        readXml(metadata.getValue(MANIFEST_ENTRY), INVALID_MANIFEST, ::checkManifestEntries)
        readXml(metadata.getValue(CONTENT_ENTRY), INVALID_CONTENT, ::checkContent)
        sideRoots.forEach { (entry, root) ->
            metadata[entry]?.let { xml ->
                readXml(xml, INVALID_CONTENT) { reader ->
                    scanXml(reader, INVALID_CONTENT) { depth ->
                        if (depth == 1) {
                            require(reader.namespaceURI == root.first && reader.localName == root.second) {
                                INVALID_CONTENT
                            }
                        }
                    }
                }
            }
        }
        return metadata.getValue(CONTENT_ENTRY)
    }

    private fun checkPackagePart(name: String) {
        require(name in sideRoots || name in supportedParts) { "Unsupported spreadsheet package part." }
    }

    private val supportedParts =
        setOf(MIME_ENTRY, MANIFEST_ENTRY, CONTENT_ENTRY, "META-INF/", "Configurations2/", "Thumbnails/", "Thumbnails/thumbnail.png")

    private fun <T> readXml(
        bytes: ByteArray,
        error: String,
        verify: (XMLStreamReader) -> T,
    ): T {
        val factory =
            XMLInputFactory.newDefaultFactory().apply {
                setProperty(XMLInputFactory.SUPPORT_DTD, false)
                setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
                setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "")
                xmlResolver =
                    javax.xml.stream.XMLResolver { _, _, _, _ ->
                        throw XMLStreamException(error)
                    }
            }
        try {
            val reader = factory.createXMLStreamReader(ByteArrayInputStream(bytes))
            try {
                return verify(reader)
            } finally {
                reader.close()
            }
        } catch (_: XMLStreamException) {
            // Parser details may contain spreadsheet content and must not reach logs.
            throw IllegalArgumentException(error)
        }
    }

    private fun checkContent(reader: XMLStreamReader) {
        var insideBody = false
        var foundSpreadsheet = false
        scanXml(reader, INVALID_CONTENT) { depth ->
            when (depth) {
                1 -> require(reader.officeElement("document-content")) { INVALID_CONTENT }
                2 -> insideBody = reader.officeElement("body")
                3 ->
                    if (insideBody) {
                        require(!foundSpreadsheet && reader.officeElement("spreadsheet")) { INVALID_CONTENT }
                        foundSpreadsheet = true
                    }
            }
        }
        require(foundSpreadsheet) { INVALID_CONTENT }
    }

    private fun XMLStreamReader.officeElement(name: String): Boolean = namespaceURI == OFFICE_NS && localName == name

    private fun checkManifestEntries(reader: XMLStreamReader) {
        val paths = HashSet<String>()
        scanXml(reader, INVALID_MANIFEST) { depth ->
            require(reader.namespaceURI == MANIFEST_NS) { INVALID_MANIFEST }
            when (depth) {
                1 -> require(reader.localName == "manifest") { INVALID_MANIFEST }
                2 -> checkFileEntry(reader, paths)
                else -> throw IllegalArgumentException("Encrypted or extended spreadsheet manifests are not supported.")
            }
        }
        require("/" in paths && CONTENT_ENTRY in paths) { INVALID_MANIFEST }
    }

    private fun scanXml(
        reader: XMLStreamReader,
        error: String,
        onElement: (Int) -> Unit,
    ) {
        var depth = 0
        var elements = 0
        while (reader.hasNext()) {
            when (reader.next()) {
                XMLStreamConstants.START_ELEMENT -> {
                    depth += 1
                    elements += 1
                    require(
                        depth <= MAX_XML_DEPTH &&
                            elements <= MAX_XML_ELEMENTS &&
                            reader.attributeCount + reader.namespaceCount <= MAX_XML_ATTRIBUTES,
                    ) { error }
                    onElement(depth)
                }
                XMLStreamConstants.END_ELEMENT -> depth -= 1
                XMLStreamConstants.DTD,
                XMLStreamConstants.ENTITY_REFERENCE,
                -> throw IllegalArgumentException(error)
            }
        }
    }

    private fun checkFileEntry(
        reader: XMLStreamReader,
        paths: MutableSet<String>,
    ) {
        require(reader.localName == "file-entry") { INVALID_MANIFEST }
        val path = reader.getAttributeValue(MANIFEST_NS, "full-path")
        require(path != null && path.isNotEmpty() && paths.size < MAX_MANIFEST_ENTRIES && paths.add(path)) {
            INVALID_MANIFEST
        }
        if (path == "/") {
            require(reader.getAttributeValue(MANIFEST_NS, "media-type") == ODS_MIME) { INVALID_TYPE }
        }
    }
}
