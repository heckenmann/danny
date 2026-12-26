/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.nio.charset.StandardCharsets.UTF_16LE
import java.nio.file.Path

/** Resolves the private storage owned by Danny's fixed Windows AppContainer profile. */
internal class WindowsAppContainerProfile(
    private val profileName: String,
) : AutoCloseable {
    private val arena = Arena.ofShared()
    private val linker = Linker.nativeLinker()
    private val userenv = SymbolLookup.libraryLookup("userenv", arena)
    private val ole32 = SymbolLookup.libraryLookup("ole32", arena)
    private val advapi32 = SymbolLookup.libraryLookup("advapi32", arena)
    private val kernel32 = SymbolLookup.libraryLookup("kernel32", arena)
    private var sid: MemorySegment? = null
    private var directory: Path? = null

    /** Creates or opens the profile and returns its AppContainer-owned storage directory. */
    fun storageDirectory(): Path {
        directory?.let { return it }
        val profileSid = appContainerSid()
        val folderAddress = arena.allocate(ValueLayout.ADDRESS)
        val sidTextAddress = arena.allocate(ValueLayout.ADDRESS)
        val converted =
            call(
                advapi32,
                "ConvertSidToStringSidW",
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
                profileSid,
                sidTextAddress,
            ) as Int
        if (converted == 0) throw IOException("The isolated PDF worker profile SID is invalid")
        val sidText = sidTextAddress.get(ValueLayout.ADDRESS, 0)
        val result =
            try {
                call(
                    userenv,
                    "GetAppContainerFolderPath",
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
                    sidText,
                    folderAddress,
                ) as Int
            } finally {
                call(kernel32, "LocalFree", FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS), sidText)
            }
        if (result < 0) throw IOException("The isolated PDF worker storage is unavailable (HRESULT 0x${result.toUInt().toString(16)})")
        val folder = folderAddress.get(ValueLayout.ADDRESS, 0)
        return try {
            Path.of(readWideString(folder)).also { directory = it }
        } finally {
            call(ole32, "CoTaskMemFree", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS), folder)
        }
    }

    /** Starts a renderer process associated with this profile and grants it no extra capabilities. */
    fun start(
        java: Path,
        arguments: List<String>,
        workingDirectory: Path,
        errorFile: Path?,
    ): Process = WindowsAppContainerProcess.start(java, arguments, workingDirectory, appContainerSid(), errorFile)

    private fun appContainerSid(): MemorySegment {
        sid?.let { return it }
        val name = arena.allocateFrom(profileName, UTF_16LE)
        val sidAddress = arena.allocate(ValueLayout.ADDRESS)
        var result =
            call(
                userenv,
                "CreateAppContainerProfile",
                FunctionDescriptor.of(
                    ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS,
                ),
                name,
                arena.allocateFrom(PROFILE_DISPLAY_NAME, UTF_16LE),
                arena.allocateFrom(PROFILE_DESCRIPTION, UTF_16LE),
                MemorySegment.NULL,
                0,
                sidAddress,
            ) as Int
        if (result == PROFILE_ALREADY_EXISTS) {
            result =
                call(
                    userenv,
                    "DeriveAppContainerSidFromAppContainerName",
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
                    name,
                    sidAddress,
                ) as Int
        }
        if (result < 0) throw IOException("The isolated PDF worker profile is unavailable (HRESULT 0x${result.toUInt().toString(16)})")
        return sidAddress.get(ValueLayout.ADDRESS, 0).also { sid = it }
    }

    override fun close() {
        try {
            sid?.let {
                val result =
                    call(
                        userenv,
                        "DeleteAppContainerProfile",
                        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
                        arena.allocateFrom(profileName, UTF_16LE),
                    ) as Int
                if (result <
                    0
                ) {
                    throw IOException(
                        "The isolated PDF worker profile could not be removed (HRESULT 0x${result.toUInt().toString(16)})",
                    )
                }
            }
        } finally {
            try {
                sid?.let { call(advapi32, "FreeSid", FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS), it) }
            } finally {
                arena.close()
            }
        }
    }

    private fun readWideString(pointer: MemorySegment): String {
        val wideChars = pointer.reinterpret(MAX_PROFILE_PATH_BYTES.toLong())
        val bytes = ByteArrayOutputStream()
        var offset = 0L
        while (offset + ValueLayout.JAVA_SHORT.byteSize() <= wideChars.byteSize()) {
            val character = wideChars.get(ValueLayout.JAVA_SHORT, offset)
            if (character.toInt() == 0) return bytes.toByteArray().toString(UTF_16LE)
            bytes.write(character.toInt() and 0xff)
            bytes.write(character.toInt() ushr 8 and 0xff)
            offset += ValueLayout.JAVA_SHORT.byteSize()
        }
        throw IOException("The isolated PDF worker storage path is invalid")
    }

    private fun call(
        lookup: SymbolLookup,
        name: String,
        descriptor: FunctionDescriptor,
        vararg arguments: Any,
    ): Any? =
        linker
            .downcallHandle(lookup.find(name).orElseThrow { IOException("Windows API $name is unavailable") }, descriptor)
            .invokeWithArguments(*arguments)

    private companion object {
        private const val PROFILE_DISPLAY_NAME = "Danny PDF Renderer"
        private const val PROFILE_DESCRIPTION = "Isolated PDF rendering worker storage"
        private const val MAX_PROFILE_PATH_BYTES = 131_072
        private val PROFILE_ALREADY_EXISTS = 0x800700B7L.toInt() // HRESULT_FROM_WIN32(ERROR_ALREADY_EXISTS)
    }
}
