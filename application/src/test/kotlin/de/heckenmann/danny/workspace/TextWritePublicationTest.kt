/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Exercises real no-clobber text publication and staging cleanup. */
class TextWritePublicationTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `new complete text is published and staging is removed`() {
        val directory = root.toRealPath()
        val destination = directory.resolve("note.txt")
        val text = "one\r\nZürich\n"
        val writer = TextWritePublication(TextWriteTarget { destination })
        assertEquals(text, writer.create(text, 1024, Files::readString))
        assertEquals(listOf(destination), Files.list(directory).use { it.toList() })
    }

    @Test
    fun `create-only keeps existing text unchanged`() {
        val destination = Files.writeString(root.resolve("note.txt"), "existing")
        val writer = TextWritePublication(TextWriteTarget { destination })
        val failure = assertFailsWith<IllegalArgumentException> { writer.create("new", 1024) { error("Unexpected persist") } }
        assertTrue(failure.message.orEmpty().startsWith("WRITE_CONFLICT:"))
        assertEquals("existing", Files.readString(destination))
    }

    @Test
    fun `competing destination created during staging is never overwritten`() {
        val directory = root.toRealPath()
        val destination = directory.resolve("note.txt")
        val authorizations = AtomicInteger()
        val writer =
            TextWritePublication(
                TextWriteTarget {
                    if (authorizations.incrementAndGet() == 3) Files.writeString(destination, "competitor")
                    destination
                },
            )
        val failure = assertFailsWith<IllegalArgumentException> { writer.create("new", 1024) { error("Unexpected persist") } }
        assertTrue(failure.message.orEmpty().startsWith("WRITE_CONFLICT:"))
        assertEquals("competitor", Files.readString(destination))
        assertEquals(listOf(destination), Files.list(directory).use { it.toList() })
    }

    @Test
    fun `matching replacement publishes complete text and cleans staging`() {
        val directory = root.toRealPath()
        val destination = Files.writeString(directory.resolve("note.txt"), "old")
        val writer = TextWritePublication(TextWriteTarget { destination })
        val result = writer.replace("new", 1024, revision("old"), Files::readString)
        assertEquals("new", result)
        assertEquals(listOf(destination), Files.list(directory).use { it.toList() })
    }

    @Test
    fun `matching binary replacement publishes complete bytes and cleans staging`() {
        val directory = root.toRealPath()
        val destination = Files.write(directory.resolve("workbook.ods"), byteArrayOf(1, 2, 3))
        val writer = TextWritePublication(TextWriteTarget { destination })

        val result =
            writer.publishBytes(
                byteArrayOf(4, 5, 6, 7),
                1024,
                de.heckenmann.danny.protocol.TextFileWriteIntent
                    .Replace(revision(byteArrayOf(1, 2, 3))),
                Files::readAllBytes,
            )

        assertTrue(result.contentEquals(byteArrayOf(4, 5, 6, 7)))
        assertTrue(Files.readAllBytes(destination).contentEquals(byteArrayOf(4, 5, 6, 7)))
        assertEquals(listOf(destination), Files.list(directory).use { it.toList() })
    }

    @Test
    fun `stale binary replacement keeps current bytes unchanged`() {
        val destination = Files.write(root.resolve("workbook.ods"), byteArrayOf(1, 2, 3))
        val writer = TextWritePublication(TextWriteTarget { destination })

        val failure =
            assertFailsWith<IllegalArgumentException> {
                writer.publishBytes(
                    byteArrayOf(4, 5),
                    1024,
                    de.heckenmann.danny.protocol.TextFileWriteIntent
                        .Replace(revision(byteArrayOf(9))),
                ) { error("Unexpected persist") }
            }

        assertTrue(failure.message.orEmpty().startsWith("WRITE_CONFLICT:"))
        assertTrue(Files.readAllBytes(destination).contentEquals(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun `stale replacement keeps current document unchanged`() {
        val destination = Files.writeString(root.resolve("note.txt"), "current")
        val writer = TextWritePublication(TextWriteTarget { destination })
        val failure =
            assertFailsWith<IllegalArgumentException> {
                writer.replace("new", 1024, revision("old")) { error("Unexpected persist") }
            }
        assertTrue(failure.message.orEmpty().startsWith("WRITE_CONFLICT:"))
        assertEquals("current", Files.readString(destination))
    }

    @Test
    fun `change immediately before displacement is restored unchanged`() {
        val directory = root.toRealPath()
        val destination = Files.writeString(directory.resolve("note.txt"), "old")
        val authorizations = AtomicInteger()
        val writer =
            TextWritePublication(
                TextWriteTarget {
                    if (authorizations.incrementAndGet() == 3) Files.writeString(destination, "external change")
                    destination
                },
            )
        assertFailsWith<IllegalArgumentException> {
            writer.replace("new", 1024, revision("old")) { error("Unexpected persist") }
        }
        assertEquals("external change", Files.readString(destination))
        assertEquals(listOf(destination), Files.list(directory).use { it.toList() })
    }

    @Test
    fun `document removed just before displacement is a conflict without stranded staging`() {
        val directory = root.toRealPath()
        val destination = Files.writeString(directory.resolve("note.txt"), "old")
        val authorizations = AtomicInteger()
        val writer =
            TextWritePublication(
                TextWriteTarget {
                    if (authorizations.incrementAndGet() == 3) Files.delete(destination)
                    destination
                },
            )
        val failure =
            assertFailsWith<IllegalArgumentException> {
                writer.replace("new", 1024, revision("old")) { error("Unexpected persist") }
            }
        assertEquals("WRITE_CONFLICT: expected document is unavailable", failure.message)
        assertEquals(emptyList(), Files.list(directory).use { it.toList() })
    }

    @Test
    fun `competing file is not clobbered and original survives lease recovery`() {
        val directory = root.toRealPath()
        val destination = Files.writeString(directory.resolve("note.txt"), "old")
        val authorizations = AtomicInteger()
        val writer =
            TextWritePublication(
                TextWriteTarget {
                    if (authorizations.incrementAndGet() == 4) Files.writeString(destination, "competitor")
                    destination
                },
            )
        val failure =
            assertFailsWith<IllegalArgumentException> {
                writer.replace("new", 1024, revision("old")) { error("Unexpected persist") }
            }
        assertTrue(failure.message.orEmpty().startsWith("WRITE_CONFLICT: original retained"))
        assertEquals("competitor", Files.readString(destination))
        WorkspaceStagingLease.recoverAbandoned(directory) { error("Unexpected recovery failure") }
        val recovery = Files.list(directory).use { it.filter(Files::isDirectory).findFirst().orElseThrow() }
        assertEquals("old", Files.readString(recovery.resolve("original")))
        assertEquals("note.txt", Files.readString(recovery.resolve(TEXT_RECOVERY_DESTINATION)))
    }

    @Test
    fun `metadata failure rolls back to original content`() {
        val directory = root.toRealPath()
        val destination = Files.writeString(directory.resolve("note.txt"), "old")
        val writer = TextWritePublication(TextWriteTarget { destination })
        assertFailsWith<IllegalStateException> {
            writer.replace("new", 1024, revision("old")) { error("Metadata failed") }
        }
        assertEquals("old", Files.readString(destination))
        assertEquals(listOf(destination), Files.list(directory).use { it.toList() })
    }

    private fun revision(text: String): String = textContentDigest(text.encodeToByteArray())

    private fun revision(bytes: ByteArray): String = textContentDigest(bytes)
}
