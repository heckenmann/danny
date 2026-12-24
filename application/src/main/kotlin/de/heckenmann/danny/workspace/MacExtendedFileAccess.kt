/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemoryLayout.PathElement.groupElement
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

private const val ACL_TYPE_EXTENDED = 0x100
private const val ACL_FIRST_ENTRY = 0
private const val ERR_NO_ENTRY = 2
private const val ERR_INVALID = 22

/** Refuses a named Darwin access list rather than replacing it with only POSIX mode bits. */
internal fun requirePlainMacAccess(path: Path) {
    val result = runCatching { DarwinAclProbe.inspect(path) }.getOrNull()
    require(result != null) { "WRITE_UNAVAILABLE: cannot verify extended macOS file access controls" }
    require(!result) { "WRITE_UNAVAILABLE: replacement cannot preserve this file's extended access controls" }
}

private object DarwinAclProbe {
    private val linker = Linker.nativeLinker()
    private val lookup = linker.defaultLookup()
    private val capturedErrno = Linker.Option.captureCallState("errno")
    private val stateLayout = Linker.Option.captureStateLayout()
    private val errnoOffset = stateLayout.byteOffset(groupElement("errno"))
    private val getLink =
        linker.downcallHandle(
            lookup.find("acl_get_link_np").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
            capturedErrno,
        )
    private val getEntry =
        linker.downcallHandle(
            lookup.find("acl_get_entry").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
            capturedErrno,
        )
    private val free =
        linker.downcallHandle(
            lookup.find("acl_free").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
        )

    /** Returns null when the native metadata cannot be verified. */
    fun inspect(path: Path): Boolean? =
        Arena.ofConfined().use { arena ->
            val state = arena.allocate(stateLayout)
            val acl = getLink.invokeWithArguments(state, arena.allocateFrom(path.toString()), ACL_TYPE_EXTENDED) as MemorySegment
            if (acl == MemorySegment.NULL) {
                val missing = state.get(ValueLayout.JAVA_INT, errnoOffset) == ERR_NO_ENTRY
                return@use if (missing && Files.isRegularFile(path, NOFOLLOW_LINKS)) false else null
            }
            // Darwin uses the all-bits-set pointer as a remove-ACL sentinel rather than an allocation.
            if (acl.address() == -1L) return@use false
            val entry = arena.allocate(ValueLayout.ADDRESS)
            try {
                val code = getEntry.invokeWithArguments(state, acl, ACL_FIRST_ENTRY, entry) as Int
                when {
                    code == 0 -> true
                    state.get(ValueLayout.JAVA_INT, errnoOffset) == ERR_INVALID -> false
                    else -> null
                }
            } finally {
                free.invokeWithArguments(acl)
            }
        }
}
