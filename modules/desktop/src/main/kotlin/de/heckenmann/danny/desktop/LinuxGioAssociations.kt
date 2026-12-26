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
import java.lang.invoke.MethodHandle
import java.nio.file.Path

private val address = ValueLayout.ADDRESS
private val nullPointer = MemorySegment.NULL
private const val GIO_NAME_LIMIT = 16_384L
private const val G_FILE_QUERY_INFO_NOFOLLOW_SYMLINKS = 1

// GIO registers process-wide types and plugins; keep these libraries loaded while Danny runs.
private val gioLibrary by lazy { SymbolLookup.libraryLookup("libgio-2.0.so.0", Arena.global()) }
private val glibLibrary by lazy { SymbolLookup.libraryLookup("libglib-2.0.so.0", Arena.global()) }
private val gobjectLibrary by lazy { SymbolLookup.libraryLookup("libgobject-2.0.so.0", Arena.global()) }

/** Native GIO calls and their ownership rules, scoped to one synchronous desktop operation. */
internal class LinuxGioAssociations(
    private val arena: Arena,
) {
    private val linker = Linker.nativeLinker()
    private val gio = gioLibrary
    private val glib = glibLibrary
    private val gobject = gobjectLibrary
    private val fileNew = pointer("g_file_new_for_path", address)
    private val query = pointer("g_file_query_info", address, address, ValueLayout.JAVA_INT, address, address)
    private val contentType = pointer("g_file_info_get_content_type", address)
    private val appsForType = pointer("g_app_info_get_all_for_type", address)
    private val appId = pointer("g_app_info_get_id", address)
    private val appName = pointer("g_app_info_get_display_name", address)
    private val shouldShow =
        linker.downcallHandle(gio.findOrThrow("g_app_info_should_show"), FunctionDescriptor.of(ValueLayout.JAVA_INT, address))
    private val launch =
        linker.downcallHandle(
            gio.findOrThrow("g_app_info_launch"),
            FunctionDescriptor.of(ValueLayout.JAVA_INT, address, address, address, address),
        )
    private val append = pointer("g_list_append", address, address, library = glib)
    private val free = linker.downcallHandle(glib.findOrThrow("g_list_free"), FunctionDescriptor.ofVoid(address))
    private val freeFull = linker.downcallHandle(glib.findOrThrow("g_list_free_full"), FunctionDescriptor.ofVoid(address, address))
    private val unrefAddress = gobject.findOrThrow("g_object_unref")
    private val unref = linker.downcallHandle(unrefAddress, FunctionDescriptor.ofVoid(address))

    /** Creates an owned GFile for a validated local path. */
    fun fileForPath(file: Path): MemorySegment = (fileNew.invokeWithArguments(arena.allocateFrom(file.toString())) as MemorySegment)

    /** Releases one reference transferred by GIO. */
    fun releaseObject(pointer: MemorySegment) {
        if (pointer != nullPointer) unref.invokeWithArguments(pointer)
    }

    /** Resolves app associations using GIO's detection on the local copy. */
    fun <T> withFileApplications(
        file: MemorySegment,
        operation: (MemorySegment) -> T,
    ): T? {
        val attribute = arena.allocateFrom("standard::content-type")
        val info =
            query.invokeWithArguments(
                file,
                attribute,
                G_FILE_QUERY_INFO_NOFOLLOW_SYMLINKS,
                nullPointer,
                nullPointer,
            ) as MemorySegment
        if (info == nullPointer) return null
        try {
            val type = contentType.invokeWithArguments(info) as MemorySegment
            if (type == nullPointer) return null
            val list = appsForType.invokeWithArguments(type) as MemorySegment
            try {
                return operation(list)
            } finally {
                freeFull.invokeWithArguments(list, unrefAddress)
            }
        } finally {
            releaseObject(info)
        }
    }

    /** Materializes a visible app's ID and name before releasing native references. */
    fun describe(app: MemorySegment): DesktopWorkspaceAssociation? {
        if (shouldShow.invokeWithArguments(app) as Int == 0) return null
        val id = (appId.invokeWithArguments(app) as MemorySegment).cString() ?: return null
        val name = (appName.invokeWithArguments(app) as MemorySegment).cString() ?: return null
        return DesktopWorkspaceAssociation(id, name)
    }

    /** Launches the selected native association with exactly one file. */
    fun launch(
        app: MemorySegment,
        file: MemorySegment,
    ): Boolean {
        val oneFile = append.invokeWithArguments(nullPointer, file) as MemorySegment
        return try {
            launch.invokeWithArguments(app, oneFile, nullPointer, nullPointer) as Int != 0
        } finally {
            free.invokeWithArguments(oneFile)
        }
    }

    private fun pointer(
        symbol: String,
        vararg arguments: ValueLayout,
        library: SymbolLookup = gio,
    ): MethodHandle = linker.downcallHandle(library.findOrThrow(symbol), FunctionDescriptor.of(address, *arguments))

    private fun MemorySegment.cString(): String? = takeUnless { it == nullPointer }?.reinterpret(GIO_NAME_LIMIT)?.getString(0)
}
