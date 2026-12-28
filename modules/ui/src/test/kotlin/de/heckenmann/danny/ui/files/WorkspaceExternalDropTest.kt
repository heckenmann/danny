/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WorkspaceExternalDropTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `file URIs preserve multiple paths and reject malformed payloads`() {
        val files = listOf(root.resolve("one file.txt"), root.resolve("two.txt"))
        assertEquals(files.map(Path::toFile), workspaceDroppedFiles(files.map { it.toUri().toString() }))
        assertNull(workspaceDroppedFiles(listOf(files.first().toUri().toString(), "https://example.com/file")))
    }
}
