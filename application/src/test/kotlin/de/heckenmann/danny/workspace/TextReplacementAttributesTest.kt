/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFileAttributes
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.assertEquals

/** Verifies that staging preserves the original file's POSIX access controls. */
class TextReplacementAttributesTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `replacement preserves the original mode owner and group without changing the source`() {
        assumeTrue(Files.getFileStore(root).supportsFileAttributeView("posix"))
        val source = Files.writeString(root.resolve("source.txt"), "old")
        val staged = Files.writeString(root.resolve("staged.txt"), "new")
        Files.setPosixFilePermissions(source, PosixFilePermissions.fromString("rw-r-----"))
        Files.setPosixFilePermissions(staged, PosixFilePermissions.fromString("rw-------"))

        preserveTextReplacementAccess(source, staged)

        val expected = Files.readAttributes(source, PosixFileAttributes::class.java)
        val actual = Files.readAttributes(staged, PosixFileAttributes::class.java)
        assertEquals(expected.permissions(), actual.permissions())
        assertEquals(expected.owner(), actual.owner())
        assertEquals(expected.group(), actual.group())
        assertEquals("old", Files.readString(source))
        assertEquals("new", Files.readString(staged))
    }
}
