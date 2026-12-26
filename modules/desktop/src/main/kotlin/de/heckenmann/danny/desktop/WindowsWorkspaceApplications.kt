/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import kotlin.io.path.extension

private const val COINIT_APARTMENTTHREADED = 2
private const val ASSOC_FILTER_NONE = 0
private const val NO_ASSOCIATION = -2147023741
private const val MAX_ASSOCIATIONS = 1024
private const val MAX_WINDOWS_STRING_BYTES = 65536L

// COM vtable positions, including the three inherited IUnknown methods.
private const val RELEASE = 2
private const val ENUM_NEXT = 3
private const val GET_NAME = 3
private const val GET_UI_NAME = 4
private const val INVOKE = 8
private const val BIND_TO_HANDLER = 3

private const val IID_SHELL_ITEM = "{43826D1E-E718-42EE-BC55-A1E261C37BFE}"
private const val IID_DATA_OBJECT = "{0000010E-0000-0000-C000-000000000046}"
private const val BHID_DATA_OBJECT = "{B8C0BD9F-ED24-455C-83E6-D5390C4FE8C4}"

/** Enumerates Windows Shell associations and invokes only the selected handler for one local document. */
internal class WindowsWorkspaceApplications : DesktopWorkspaceAssociations {
    override fun forFile(file: Path): List<DesktopWorkspaceAssociation> =
        withWindowsAssociations(file, emptyList()) { shell, extension ->
            buildList {
                shell.visitHandlers(extension) { handler ->
                    shell.association(handler)?.let(::add)
                    false
                }
            }.distinctBy(DesktopWorkspaceAssociation::id)
        }

    override fun launch(
        file: Path,
        choice: DesktopWorkspaceAssociation,
    ): Boolean =
        withWindowsAssociations(file, false) { shell, extension ->
            var launched = false
            shell.visitHandlers(extension) { handler ->
                if (shell.association(handler) != choice) return@visitHandlers false
                launched = shell.openDocument(handler, file)
                true
            }
            launched
        }

    private fun <T> withWindowsAssociations(
        file: Path,
        noExtension: T,
        operation: (WindowsAssociationShell, String) -> T,
    ): T {
        require(file.isAbsolute && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) { "The local document is missing." }
        val extension = file.extension
        if (extension.isEmpty()) return noExtension
        return Arena.ofConfined().use { arena ->
            val shell = WindowsAssociationShell(arena)
            shell.inApartment { operation(shell, ".$extension") }
        }
    }
}

private class WindowsAssociationShell(
    private val arena: Arena,
) {
    private val linker = Linker.nativeLinker()
    private val shell = SymbolLookup.libraryLookup("shell32.dll", arena)
    private val ole = SymbolLookup.libraryLookup("ole32.dll", arena)
    private val address = ValueLayout.ADDRESS
    private val int = ValueLayout.JAVA_INT
    private val nil = MemorySegment.NULL
    private val initialize = linker.downcallHandle(ole.findOrThrow("CoInitializeEx"), FunctionDescriptor.of(int, address, int))
    private val uninitialize = linker.downcallHandle(ole.findOrThrow("CoUninitialize"), FunctionDescriptor.ofVoid())
    private val free = linker.downcallHandle(ole.findOrThrow("CoTaskMemFree"), FunctionDescriptor.ofVoid(address))
    private val parseGuid = linker.downcallHandle(ole.findOrThrow("CLSIDFromString"), FunctionDescriptor.of(int, address, address))
    private val enumerate =
        linker.downcallHandle(shell.findOrThrow("SHAssocEnumHandlers"), FunctionDescriptor.of(int, address, int, address))
    private val createItem =
        linker.downcallHandle(
            shell.findOrThrow("SHCreateItemFromParsingName"),
            FunctionDescriptor.of(int, address, address, address, address),
        )

    fun <T> inApartment(action: () -> T): T {
        check((initialize.invokeWithArguments(nil, COINIT_APARTMENTTHREADED) as Int) >= 0) {
            "Could not initialize Windows application associations."
        }
        try {
            return action()
        } finally {
            uninitialize.invokeWithArguments()
        }
    }

    /** Stops at the first handler for which visitor returns true. */
    fun visitHandlers(
        extension: String,
        visitor: (MemorySegment) -> Boolean,
    ) {
        val out = arena.allocate(address)
        val result = enumerate.invokeWithArguments(wide(extension), ASSOC_FILTER_NONE, out) as Int
        if (result == NO_ASSOCIATION) return
        check(result >= 0) { "Could not read Windows application associations." }
        val enumerator = out.get(address, 0)
        if (enumerator == nil) return
        useInterface(enumerator) {
            val next = method(enumerator, ENUM_NEXT, int, address, address)
            val fetched = arena.allocate(int)
            repeat(MAX_ASSOCIATIONS) {
                out.set(address, 0, nil)
                val status = next.invokeWithArguments(enumerator, 1, out, fetched) as Int
                check(status >= 0) { "Could not read the next Windows application association." }
                val handler = out.get(address, 0)
                if (handler == nil) return@useInterface
                if (useInterface(handler) { visitor(handler) }) return@useInterface
            }
        }
    }

    fun association(handler: MemorySegment): DesktopWorkspaceAssociation? {
        val id = handlerString(handler, GET_NAME)?.takeIf(String::isNotBlank) ?: return null
        val name = handlerString(handler, GET_UI_NAME)?.takeIf(String::isNotBlank) ?: return null
        return DesktopWorkspaceAssociation(id, name)
    }

    fun openDocument(
        handler: MemorySegment,
        file: Path,
    ): Boolean {
        val out = arena.allocate(address)
        val result = createItem.invokeWithArguments(wide(file.toString()), nil, guid(IID_SHELL_ITEM), out) as Int
        if (result < 0) return false
        val item = out.get(address, 0)
        if (item == nil) return false
        return useInterface(item) {
            out.set(address, 0, nil)
            val bind = method(item, BIND_TO_HANDLER, address, address, address, address)
            val bound = bind.invokeWithArguments(item, nil, guid(BHID_DATA_OBJECT), guid(IID_DATA_OBJECT), out) as Int
            val data = out.get(address, 0)
            if (bound < 0 || data == nil) return@useInterface false
            useInterface(data) { (method(handler, INVOKE, address).invokeWithArguments(handler, data) as Int) == 0 }
        }
    }

    private fun handlerString(
        handler: MemorySegment,
        slot: Int,
    ): String? {
        val out = arena.allocate(address)
        val result = method(handler, slot, address).invokeWithArguments(handler, out) as Int
        val value = out.get(address, 0)
        if (value == nil) return null
        try {
            return if (result < 0) null else value.reinterpret(MAX_WINDOWS_STRING_BYTES).getString(0, Charsets.UTF_16LE)
        } finally {
            free.invokeWithArguments(value)
        }
    }

    private fun <T> useInterface(
        pointer: MemorySegment,
        action: () -> T,
    ): T =
        try {
            action()
        } finally {
            method(pointer, RELEASE).invokeWithArguments(pointer)
        }

    private fun method(
        pointer: MemorySegment,
        slot: Int,
        vararg arguments: ValueLayout,
    ): java.lang.invoke.MethodHandle {
        val pointerSize = address.byteSize()
        val table = pointer.reinterpret(pointerSize).get(address, 0)
        val symbol = table.reinterpret((slot + 1) * pointerSize).getAtIndex(address, slot.toLong())
        return linker.downcallHandle(symbol, FunctionDescriptor.of(int, address, *arguments))
    }

    private fun wide(value: String): MemorySegment = arena.allocateFrom(value, Charsets.UTF_16LE)

    private fun guid(value: String): MemorySegment =
        arena.allocate(16, 4).also {
            check((parseGuid.invokeWithArguments(wide(value), it) as Int) == 0) { "Could not initialize a Windows Shell identifier." }
        }
}
