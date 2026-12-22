/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.DirectoryAccessMode
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.net.URI
import java.nio.file.AccessDeniedException
import java.nio.file.FileSystemException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SecureDirectoryStream
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exercises actual owner-side filesystem attributes with capability-aware assertions. */
class DirectoryEntryAttributeAccessTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun `stat and attribute listing agree for regular files and directories`() {
        val root = Files.createDirectory(temp.resolve("grant")).toRealPath()
        val file = Files.writeString(root.resolve("script.sh"), "hello")
        Files.createDirectory(root.resolve("nested"))
        val access = access(root, DirectoryAccessMode.READ_ONLY)
        val stat = access.stat("script.sh")
        val list = access.list("").associateBy { it.path }
        assertEquals(stat, list.getValue("script.sh"))
        assertTrue(list.getValue("nested").directory)
        assertEquals(5L, stat.sizeBytes)
        if (stat.ownerSupported) assertEquals(Files.getOwner(file).name, stat.owner) else assertNull(stat.owner)
        if (stat.posixPermissionsSupported) {
            assertEquals(PosixFilePermissions.toString(Files.getPosixFilePermissions(file)), stat.permissions)
            assertTrue(stat.mode!!.matches(Regex("0[0-7]{3}")))
            assertFalse(stat.group.isNullOrBlank())
        } else {
            assertNull(stat.mode)
            assertNull(stat.permissions)
        }
    }

    @Test
    fun `secure POSIX mutations update the exact file and return current attributes`() {
        val root = Files.createDirectory(temp.resolve("grant")).toRealPath()
        val file = Files.writeString(root.resolve("script.sh"), "hello")
        val other = Files.writeString(root.resolve("other.txt"), "unchanged")
        assumeTrue(Files.getFileStore(file).supportsFileAttributeView("posix"))
        assumeTrue(Files.newDirectoryStream(root.root).use { it is SecureDirectoryStream<*> })
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"))
        val originalOther = Files.getPosixFilePermissions(other)
        val access = access(root, DirectoryAccessMode.READ_WRITE)
        assertEquals("0755", access.setPermissions("script.sh", "0755").mode)
        assertEquals(PosixFilePermissions.fromString("rwxr-xr-x"), Files.getPosixFilePermissions(file))
        assertEquals("0644", access.setPermissions("script.sh", "0644").mode)
        assertEquals(originalOther, Files.getPosixFilePermissions(other))
        val owner = Files.getOwner(file).name
        assertEquals(owner, access.setOwner("script.sh", owner).owner)
        val unknown = assertFails { access.setOwner("script.sh", "danny-unknown-principal-357-xyz") }
        assertTrue(unknown.message!!.startsWith("UNKNOWN_PRINCIPAL"))
    }

    @Test
    fun `readonly grants malformed modes and unsafe paths fail before mutation`() {
        val root = Files.createDirectory(temp.resolve("grant")).toRealPath()
        val file = Files.writeString(root.resolve("file.txt"), "hello")
        val readonly = access(root, DirectoryAccessMode.READ_ONLY)
        val readwrite = access(root, DirectoryAccessMode.READ_WRITE)
        assertTrue(assertFails { readonly.setPermissions("file.txt", "0755") }.message!!.startsWith("ACCESS_DENIED"))
        assertTrue(assertFails { readonly.setOwner("file.txt", "user") }.message!!.startsWith("ACCESS_DENIED"))
        listOf("755", "1755", "0778", "-001", "0x77", "07555").forEach { mode ->
            assertTrue(assertFails { readwrite.setPermissions("file.txt", mode) }.message!!.startsWith("INVALID_MODE"))
        }
        listOf(file.toString(), "../file.txt", "C:/file.txt", "folder/../file.txt", "a\u0000b").forEach { path ->
            assertFails { readwrite.stat(path) }
        }
        assertFails { readwrite.setPermissions("", "0755") }
        val link = root.resolve("link.txt")
        if (runCatching { Files.createSymbolicLink(link, file) }.isSuccess) {
            assertFails { readwrite.stat("link.txt") }
            assertFails { readwrite.setPermissions("link.txt", "0777") }
            assertFails { readwrite.setOwner("link.txt", "user") }
            assertFalse(readwrite.list("").any { it.path == "link.txt" })
        }
        assertEquals("hello", Files.readString(file))
    }

    @Test
    fun `external directory links and a lost live capability fail closed`() {
        val root = Files.createDirectory(temp.resolve("grant")).toRealPath()
        val outside = Files.createDirectory(temp.resolve("outside")).toRealPath()
        val outsideFile = Files.writeString(outside.resolve("file.txt"), "outside")
        var available = true
        val access = DirectoryEntryAttributeAccess(root, DirectoryAccessMode.READ_WRITE) { available }
        if (runCatching { Files.createSymbolicLink(root.resolve("escape"), outside) }.isSuccess) {
            assertFails { access.stat("escape/file.txt") }
            assertFails { access.setPermissions("escape/file.txt", "0777") }
            assertFails { access.setOwner("escape/file.txt", "user") }
        }
        available = false
        assertTrue(assertFails { access.stat("") }.message!!.startsWith("ACCESS_DENIED"))
        assertEquals("outside", Files.readString(outsideFile))
    }

    @Test
    fun `non POSIX provider reports capability flags and rejects mutations`() {
        val archive = temp.resolve("metadata.zip")
        FileSystems.newFileSystem(URI.create("jar:" + archive.toUri()), mapOf("create" to "true")).use { zip ->
            val root = zip.getPath("/")
            Files.writeString(root.resolve("file.txt"), "zip")
            val access = access(root, DirectoryAccessMode.READ_WRITE)
            val stat = access.stat("file.txt")
            assertFalse(stat.posixPermissionsSupported)
            assertFalse(stat.ownerSupported)
            assertNull(stat.owner)
            assertNull(stat.mode)
            assertTrue(assertFails { access.setPermissions("file.txt", "0755") }.message!!.startsWith("UNSUPPORTED"))
            assertTrue(assertFails { access.setOwner("file.txt", "user") }.message!!.startsWith("UNSUPPORTED"))
        }
    }

    @Test
    fun `operating system permission denials and IO errors never leak host paths`() {
        val privatePath = temp.resolve("private").toString()
        val denied = assertFails { directoryAttributeOperation<Unit> { throw AccessDeniedException(privatePath) } }
        assertTrue(denied.message!!.startsWith("ACCESS_DENIED"))
        assertFalse(denied.message!!.contains(privatePath))
        val notPermitted =
            assertFails {
                directoryAttributeOperation<Unit> { throw FileSystemException(privatePath, null, "Operation not permitted") }
            }
        assertTrue(notPermitted.message!!.startsWith("ACCESS_DENIED"))
        val failure = assertFails { directoryAttributeOperation<Unit> { throw FileSystemException(privatePath) } }
        assertTrue(failure.message!!.startsWith("IO_ERROR"))
        assertFalse(failure.message!!.contains(privatePath))
    }

    @Test
    fun `a relocated parent cannot redirect the anchored operation`() {
        val root = Files.createDirectory(temp.resolve("grant")).toRealPath()
        val parent = Files.createDirectory(root.resolve("parent"))
        val file = Files.writeString(parent.resolve("file.txt"), "original")
        assumeTrue(Files.newDirectoryStream(root.root).use { it is SecureDirectoryStream<*> })
        withDirectoryAttributeTarget(file) { target ->
            target.requireCurrentEntry(file)
            val displaced = Files.move(parent, temp.resolve("displaced"))
            Files.createDirectory(parent)
            Files.writeString(file, "replacement")
            val failure = assertFails { target.requireCurrentEntry(file) }
            assertTrue(failure.message!!.startsWith("ACCESS_DENIED"))
            assertEquals("original", Files.readString(displaced.resolve("file.txt")))
            assertEquals("replacement", Files.readString(file))
        }
    }

    @Test
    fun `replacement after authorization is never modified`() {
        val root = Files.createDirectory(temp.resolve("grant")).toRealPath()
        val file = Files.writeString(root.resolve("file.txt"), "original")
        val replacement = Files.writeString(root.resolve("replacement.txt"), "replacement")
        assumeTrue(Files.getFileStore(file).supportsFileAttributeView("posix"))
        assumeTrue(Files.newDirectoryStream(root.root).use { it is SecureDirectoryStream<*> })
        val replacementPermissions = PosixFilePermissions.fromString("rw-------")
        Files.setPosixFilePermissions(replacement, replacementPermissions)
        val access =
            DirectoryEntryAttributeAccess(root, DirectoryAccessMode.READ_WRITE, {
                Files.move(file, root.resolve("original.txt"))
                Files.move(replacement, file)
            }) { true }

        assertFails { access.setPermissions("file.txt", "0755") }

        assertEquals(replacementPermissions, Files.getPosixFilePermissions(file))
        assertEquals(PosixFilePermissions.fromString("rwxr-xr-x"), Files.getPosixFilePermissions(root.resolve("original.txt")))
    }

    private fun access(
        root: Path,
        mode: DirectoryAccessMode,
    ) = DirectoryEntryAttributeAccess(root, mode) { true }
}
