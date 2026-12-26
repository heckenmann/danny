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
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

private const val APP_KIT = "/System/Library/Frameworks/AppKit.framework/AppKit"
private const val OBJC = "/usr/lib/libobjc.A.dylib"
private const val MAX_APPLICATIONS = 1024L

// The ObjC runtime owns registered framework classes for the lifetime of the JVM.
private val macObjcRuntime by lazy {
    SymbolLookup.libraryLookup(APP_KIT, Arena.global())
    SymbolLookup.libraryLookup(OBJC, Arena.global())
}

/** Queries Launch Services via NSWorkspace and supplies a selected app path, never a command. */
internal class MacWorkspaceApplications : DesktopWorkspaceAssociations {
    override fun forFile(file: Path): List<DesktopWorkspaceAssociation> =
        withWorkspace(file) { cocoa, workspace -> cocoa.associations(workspace, file) }

    override fun launch(
        file: Path,
        choice: DesktopWorkspaceAssociation,
    ): Boolean =
        withWorkspace(file) { cocoa, workspace ->
            choice in cocoa.associations(workspace, file) &&
                cocoa.openDocument(workspace, file, Path.of(choice.id))
        }

    fun launchSelectedBundle(
        file: Path,
        picked: Path,
    ): Boolean {
        val bundle = workspaceApplicationBundle(picked) ?: return false
        return withWorkspace(file) { cocoa, workspace -> cocoa.openDocument(workspace, file, bundle) }
    }

    private fun <T> withWorkspace(
        file: Path,
        block: (MacWorkspaceCocoa, MemorySegment) -> T,
    ): T {
        require(file.isAbsolute && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) { "The local document is missing." }
        return Arena.ofConfined().use { arena ->
            MacWorkspaceCocoa(arena).useWorkspace(block)
        }
    }
}

internal fun workspaceApplicationBundle(picked: Path): Path? {
    if (!picked.isAbsolute) return null
    val bundle = runCatching { picked.toRealPath() }.getOrNull() ?: return null
    if (!Files.isDirectory(bundle) || !bundle.fileName.toString().endsWith(".app", ignoreCase = true)) return null
    return bundle.takeIf { Files.isRegularFile(it.resolve("Contents/Info.plist")) }
}

private class MacWorkspaceCocoa(
    private val arena: Arena,
) {
    private val objc = macObjcRuntime
    private val linker = Linker.nativeLinker()
    private val message = objc.findOrThrow("objc_msgSend")
    private val lookupClass = link(objc.findOrThrow("objc_getClass"), ValueLayout.ADDRESS, ValueLayout.ADDRESS)
    private val lookupSelector = link(objc.findOrThrow("sel_registerName"), ValueLayout.ADDRESS, ValueLayout.ADDRESS)
    private val objectNoArgs = addressMessage()
    private val objectOneArg = addressMessage(ValueLayout.ADDRESS)
    private val objectIndex = addressMessage(ValueLayout.JAVA_LONG)
    private val numberNoArgs = link(message, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS)
    private val openTwoArgs =
        link(
            message,
            ValueLayout.JAVA_BYTE,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
        )
    private val voidNoArgs =
        linker.downcallHandle(message, FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.ADDRESS))

    fun <T> useWorkspace(block: (MacWorkspaceCocoa, MemorySegment) -> T): T {
        val pool = send(type("NSAutoreleasePool"), "new")
        check(pool != MemorySegment.NULL) { "Could not initialize the application chooser." }
        try {
            val workspace = send(type("NSWorkspace"), "sharedWorkspace")
            check(workspace != MemorySegment.NULL) { "Could not access macOS application associations." }
            return block(this, workspace)
        } finally {
            voidNoArgs.invokeWithArguments(pool, selector("drain"))
        }
    }

    fun associations(
        workspace: MemorySegment,
        file: Path,
    ): List<DesktopWorkspaceAssociation> {
        val url = send(type("NSURL"), "fileURLWithPath:", string(file.toString()))
        val urls = send(workspace, "URLsForApplicationsToOpenURL:", url)
        val count = numberNoArgs.invokeWithArguments(urls, selector("count")) as Long
        return (0L until count.coerceAtMost(MAX_APPLICATIONS))
            .mapNotNull { index ->
                association(urls, index)
            }.distinctBy(DesktopWorkspaceAssociation::id)
    }

    fun openDocument(
        workspace: MemorySegment,
        file: Path,
        app: Path,
    ): Boolean {
        // The synchronous public API returns whether the chosen app opened the document.
        val opened =
            openTwoArgs.invokeWithArguments(
                workspace,
                selector("openFile:withApplication:"),
                string(file.toString()),
                string(app.toString()),
            ) as Byte
        return opened != 0.toByte()
    }

    private fun association(
        urls: MemorySegment,
        index: Long,
    ): DesktopWorkspaceAssociation? {
        val url = objectIndex.invokeWithArguments(urls, selector("objectAtIndex:"), index) as MemorySegment
        val path = nativeString(send(url, "path"))?.let(Path::of) ?: return null
        if (!path.isAbsolute || !path.fileName.toString().endsWith(".app", ignoreCase = true)) return null
        val fileManager = send(type("NSFileManager"), "defaultManager")
        val name = nativeString(send(fileManager, "displayNameAtPath:", string(path.toString())))
        return DesktopWorkspaceAssociation(path.toString(), name?.takeIf(String::isNotBlank) ?: path.fileName.toString())
    }

    private fun nativeString(value: MemorySegment): String? {
        val cString = send(value, "UTF8String")
        return cString.takeUnless { it == MemorySegment.NULL }?.reinterpret(32768)?.getString(0)
    }

    private fun string(value: String): MemorySegment = send(type("NSString"), "stringWithUTF8String:", arena.allocateFrom(value))

    private fun type(name: String): MemorySegment = lookupClass.invokeWithArguments(arena.allocateFrom(name)) as MemorySegment

    private fun selector(name: String): MemorySegment = lookupSelector.invokeWithArguments(arena.allocateFrom(name)) as MemorySegment

    private fun send(
        target: MemorySegment,
        name: String,
    ): MemorySegment = objectNoArgs.invokeWithArguments(target, selector(name)) as MemorySegment

    private fun send(
        target: MemorySegment,
        name: String,
        argument: MemorySegment,
    ): MemorySegment = objectOneArg.invokeWithArguments(target, selector(name), argument) as MemorySegment

    private fun addressMessage(vararg arguments: ValueLayout): MethodHandle =
        link(message, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS, *arguments)

    private fun link(
        symbol: MemorySegment,
        result: ValueLayout,
        vararg arguments: ValueLayout,
    ): MethodHandle = linker.downcallHandle(symbol, FunctionDescriptor.of(result, *arguments))
}
