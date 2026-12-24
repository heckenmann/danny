/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.ValueLayout
import java.nio.file.Path

private const val MAX_ATTRIBUTE_LIST_BYTES = 64 * 1024
private const val EXTENDED_ACCESS_UNAVAILABLE = "WRITE_UNAVAILABLE: cannot verify extended Linux file access controls"
private const val EXTENDED_ACCESS_PRESENT = "WRITE_UNAVAILABLE: replacement cannot preserve this file's extended access controls"

private val listAttributes by lazy {
    val linker = Linker.nativeLinker()
    val size = linker.canonicalLayouts().getValue("size_t")
    linker.downcallHandle(
        linker.defaultLookup().find("llistxattr").orElseThrow(),
        FunctionDescriptor.of(size, ValueLayout.ADDRESS, ValueLayout.ADDRESS, size),
    )
}

/**
 * A POSIX permission mask alone does not describe the owning group's rights when a named ACL is present.
 * Inspect the original and the staged inode without following their final components before adopting POSIX modes.
 */
internal fun requirePlainLinuxAccess(path: Path) {
    val bytes =
        try {
            Arena.ofConfined().use { arena ->
                val buffer = arena.allocate(MAX_ATTRIBUTE_LIST_BYTES.toLong())
                val length =
                    (listAttributes.invokeWithArguments(arena.allocateFrom(path.toString()), buffer, buffer.byteSize()) as Number)
                        .toLong()
                require(length in 0..buffer.byteSize()) { EXTENDED_ACCESS_UNAVAILABLE }
                buffer.asSlice(0, length).toArray(ValueLayout.JAVA_BYTE)
            }
        } catch (_: Exception) {
            throw IllegalArgumentException(EXTENDED_ACCESS_UNAVAILABLE)
        }
    require(bytes.isEmpty() || bytes.last() == 0.toByte()) { EXTENDED_ACCESS_UNAVAILABLE }
    val names = bytes.decodeToString().split('\u0000')
    // Reject attributes that can carry system-specific ACLs, security labels or file capabilities.
    require(names.all { it.isEmpty() || it.startsWith("user.") }) { EXTENDED_ACCESS_PRESENT }
}
