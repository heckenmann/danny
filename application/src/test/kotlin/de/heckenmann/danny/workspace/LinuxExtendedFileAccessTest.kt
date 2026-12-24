/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Uses a synthetic named ACL to verify that an unsupported access list is never silently discarded. */
class LinuxExtendedFileAccessTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `conditional replace with an extended Linux ACL leaves the original intact`() {
        assumeTrue(System.getProperty("os.name").equals("Linux", ignoreCase = true))
        val original = Files.writeString(root.resolve("original.txt"), "keep the original")
        assumeTrue(installNamedAcl(original), "The temporary fixture filesystem must support POSIX ACLs")
        val writer = TextWritePublication(TextWriteTarget { original })
        val error =
            assertFailsWith<IllegalArgumentException> {
                writer.replace("replacement", 1024, textContentDigest("keep the original".encodeToByteArray())) {
                    error("A file with unsupported ACLs was published")
                }
            }
        assertTrue(error.message.orEmpty().contains("extended access controls"))
        assertEquals("keep the original", Files.readString(original))
        assertFailsWith<IllegalArgumentException> { requirePlainLinuxAccess(original) }
        assertEquals(1L, Files.list(root).use { it.count() })
    }

    private fun installNamedAcl(path: Path): Boolean {
        val linker = Linker.nativeLinker()
        val symbols = linker.defaultLookup()
        val size = linker.canonicalLayouts().getValue("size_t")
        val getUid = linker.downcallHandle(symbols.find("getuid").orElseThrow(), FunctionDescriptor.of(ValueLayout.JAVA_INT))
        val setAttribute =
            linker.downcallHandle(
                symbols.find("lsetxattr").orElseThrow(),
                FunctionDescriptor.of(
                    ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    size,
                    ValueLayout.JAVA_INT,
                ),
            )
        val uid = getUid.invokeWithArguments() as Int
        val data = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).putInt(2)
        data.entry(1, 6, -1) // owning user
        data.entry(2, 4, uid) // named user from the local synthetic fixture only
        data.entry(4, 0, -1) // owning group
        data.entry(16, 4, -1) // group class mask
        data.entry(32, 0, -1) // others
        return Arena.ofConfined().use { arena ->
            val bytes = arena.allocate(data.capacity().toLong())
            bytes.copyFrom(MemorySegment.ofArray(data.array()))
            setAttribute.invokeWithArguments(
                arena.allocateFrom(path.toString()),
                arena.allocateFrom("system.posix_acl_access"),
                bytes,
                bytes.byteSize(),
                0,
            ) as Int == 0
        }
    }

    private fun ByteBuffer.entry(
        tag: Short,
        mode: Short,
        uid: Int,
    ) {
        putShort(tag).putShort(mode).putInt(uid)
    }
}
