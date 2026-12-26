/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

/** Reads and launches GIO file associations without parsing desktop files or constructing commands. */
internal class LinuxWorkspaceApplications : DesktopWorkspaceAssociations {
    /** Lists applications registered for the client's local copy. */
    override fun forFile(file: Path): List<DesktopWorkspaceAssociation> =
        withAssociations(file) { api, _, apps ->
            applicationPointers(apps).mapNotNull(api::describe).distinctBy(DesktopWorkspaceAssociation::id).toList()
        }.orEmpty()

    /** Resolves the selected identity again before launching only that application with the one file. */
    override fun launch(
        file: Path,
        choice: DesktopWorkspaceAssociation,
    ): Boolean =
        withAssociations(file) { api, nativeFile, apps ->
            val selected = applicationPointers(apps).firstOrNull { api.describe(it) == choice }
            selected?.let { api.launch(it, nativeFile) } ?: false
        } ?: false

    private fun <T> withAssociations(
        file: Path,
        operation: (LinuxGioAssociations, MemorySegment, MemorySegment) -> T,
    ): T? {
        require(file.isAbsolute && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) { "The local document is missing." }
        return Arena.ofConfined().use { arena ->
            val api = LinuxGioAssociations(arena)
            val nativeFile = api.fileForPath(file)
            try {
                api.withFileApplications(nativeFile) { apps -> operation(api, nativeFile, apps) }
            } finally {
                api.releaseObject(nativeFile)
            }
        }
    }
}

private val headSize = ValueLayout.ADDRESS.byteSize() * 2

/** GList has a data pointer followed by next and previous pointers. */
private fun applicationPointers(head: MemorySegment): Sequence<MemorySegment> =
    generateSequence(head.takeUnless { it == MemorySegment.NULL }) { current ->
        current.reinterpret(headSize).get(ValueLayout.ADDRESS, ValueLayout.ADDRESS.byteSize()).takeUnless { it == MemorySegment.NULL }
    }.map { it.reinterpret(headSize).get(ValueLayout.ADDRESS, 0) }
