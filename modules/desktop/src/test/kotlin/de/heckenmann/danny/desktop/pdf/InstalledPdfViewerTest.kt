/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Verifies that desktop discovery accepts only a complete bundle in application resources. */
class InstalledPdfViewerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun `only the complete fixed application bundle can provide a viewer`() {
        val resources = temporary.root.toPath()
        val bundle = resources.resolve("pdf-renderer")
        Files.createDirectories(bundle.resolve("lib"))
        Files.createFile(bundle.resolve("danny-pdf-renderer.jar"))
        Files.createFile(bundle.resolve("kotlin-stdlib.jar"))

        // Do not fall back to a normal renderer if installation is incomplete.
        assertNull(installedRendererBundle(resources))
        Files.createFile(bundle.resolve("lib/libpdfium.so"))

        assertEquals(bundle, installedRendererBundle(resources))
        Files.createFile(bundle.resolve("lib/libpdfium.dylib"))
        assertEquals(bundle, installedRendererBundle(resources, "Mac OS X"))
        assertNull(installedRendererBundle(resources, "Windows 11"))
        Files.createDirectory(bundle.resolve("bin"))
        Files.createFile(bundle.resolve("bin/pdfium.dll"))
        assertEquals(bundle, installedRendererBundle(resources, "Windows 11"))
        assertNull(installedRendererBundle(Path.of(".")))
    }
}
