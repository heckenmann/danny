/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OdsPackagePreflightTest {
    private val odsMime = "application/vnd.oasis.opendocument.spreadsheet"

    @Test
    fun `accepts a normal spreadsheet manifested with optional metadata`() {
        assertDoesNotThrow { OdsPackagePreflight.verify(archive()) }
    }

    @Test
    fun `requires both mime declarations to identify spreadsheets`() {
        val otherMime = "application/vnd.oasis.opendocument.text"
        assertThrows(IllegalArgumentException::class.java) {
            OdsPackagePreflight.verify(archive(mime = otherMime))
        }
        assertThrows(IllegalArgumentException::class.java) {
            OdsPackagePreflight.verify(archive(manifestMime = otherMime))
        }
    }

    @Test
    fun `requires both physical and manifested workbook content`() {
        assertThrows(IllegalArgumentException::class.java) {
            OdsPackagePreflight.verify(archive(includeContent = false))
        }
        assertThrows(IllegalArgumentException::class.java) {
            OdsPackagePreflight.verify(archive(manifestContent = false))
        }
    }

    @Test
    fun `requires spreadsheet content rather than a text document body`() {
        assertThrows(IllegalArgumentException::class.java) {
            OdsPackagePreflight.verify(archive(bodyType = "text"))
        }
    }

    @Test
    fun `validates optional xml without requiring it`() {
        assertDoesNotThrow { OdsPackagePreflight.verify(archive(rdf = null)) }
        assertThrows(IllegalArgumentException::class.java) {
            OdsPackagePreflight.verify(archive(rdf = "<not-rdf/>"))
        }
    }

    private fun archive(
        mime: String = odsMime,
        manifestMime: String = odsMime,
        includeContent: Boolean = true,
        manifestContent: Boolean = true,
        bodyType: String = "spreadsheet",
        rdf: String? = """<r:RDF xmlns:r="http://www.w3.org/1999/02/22-rdf-syntax-ns#"/>""",
    ): ByteArray {
        val contentEntry = if (manifestContent) """<m:file-entry m:full-path="content.xml" m:media-type="text/xml"/>""" else ""
        val rdfEntry = if (rdf != null) """<m:file-entry m:full-path="manifest.rdf" m:media-type="application/rdf+xml"/>""" else ""
        val manifest =
            """
            <m:manifest xmlns:m="urn:oasis:names:tc:opendocument:xmlns:manifest:1.0">
              <m:file-entry m:full-path="/" m:media-type="$manifestMime"/>
              $contentEntry
              $rdfEntry
            </m:manifest>
            """.trimIndent()
        val entries = mutableMapOf("mimetype" to mime, "META-INF/manifest.xml" to manifest)
        if (rdf != null) entries["manifest.rdf"] = rdf
        if (includeContent) {
            entries["content.xml"] =
                """
                <o:document-content xmlns:o="urn:oasis:names:tc:opendocument:xmlns:office:1.0">
                  <o:body><o:$bodyType/></o:body>
                </o:document-content>
                """.trimIndent()
        }
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (name, value) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray())
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
}
