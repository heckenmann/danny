/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.skills

import de.heckenmann.danny.protocol.LocalSkillBundle
import de.heckenmann.danny.protocol.LocalSkillBundleEntry
import de.heckenmann.danny.protocol.LocalSkillBundleLimits
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.FileVisitResult.CONTINUE
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardOpenOption.READ
import java.nio.file.attribute.BasicFileAttributes

/** Captures the selected folder read-only before showing or importing a skill bundle. */
internal fun readLocalSkillFolder(selected: Path): LocalSkillBundle =
    try {
        val selectedAttributes = Files.readAttributes(selected, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        require(selectedAttributes.isDirectory) { "Select a skill folder, not a symbolic link." }
        val root = selected.toRealPath()
        val name = requireNotNull(selected.fileName) { "Select a named skill folder." }.toString()
        val entries = LocalSkillFolderReader(root, selectedAttributes).read()
        require(entries.any { it.path == "SKILL.md" && it.bytes != null }) { "A skill folder must contain a root SKILL.md file." }
        LocalSkillBundle(name, entries.sortedBy(LocalSkillBundleEntry::path))
    } catch (_: IOException) {
        throw IllegalArgumentException("The selected skill folder could not be read.")
    }

private class LocalSkillFolderReader(
    private val root: Path,
    private val selectedAttributes: BasicFileAttributes,
) {
    private val entries = mutableListOf<LocalSkillBundleEntry>()
    private var bytesRead = 0

    fun read(): List<LocalSkillBundleEntry> {
        Files.walkFileTree(
            root,
            emptySet(),
            LocalSkillBundleLimits.MAX_PATH_DEPTH + 1,
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(
                    dir: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    if (dir == root) {
                        requireSameEntry(root, selectedAttributes)
                    } else {
                        requireSameEntry(dir, attrs)
                        entries.add(LocalSkillBundleEntry(admit(dir), null))
                    }
                    return CONTINUE
                }

                override fun visitFile(
                    file: Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    val relativePath = admit(file)
                    require(attrs.isRegularFile) { "A skill folder cannot contain links or special files." }
                    requireSameEntry(file, attrs)
                    val readLimit = minOf(LocalSkillBundleLimits.MAX_FILE_BYTES, LocalSkillBundleLimits.MAX_BUNDLE_BYTES - bytesRead)
                    require(attrs.size() <= readLimit) { "Skill files exceed the 4 MiB file or 16 MiB bundle limit." }
                    val bytes = Files.newInputStream(file, READ, NOFOLLOW_LINKS).use { it.readNBytes(readLimit + 1) }
                    require(bytes.size <= readLimit) { "Skill files exceed the 4 MiB file or 16 MiB bundle limit." }
                    requireSameEntry(file, attrs)
                    bytesRead += bytes.size
                    entries.add(LocalSkillBundleEntry(relativePath, bytes))
                    return CONTINUE
                }
            },
        )
        return entries.toList()
    }

    private fun admit(path: Path): String {
        require(entries.size < LocalSkillBundleLimits.MAX_ENTRIES) { "A skill folder may contain at most 256 files and directories." }
        val relative = root.relativize(path)
        require(relative.nameCount <= LocalSkillBundleLimits.MAX_PATH_DEPTH) { "A skill path may have at most 16 components." }
        require(relative.none { '\\' in it.toString() }) { "Skill paths must be portable." }
        return relative.joinToString("/").also {
            require(it.length <= LocalSkillBundleLimits.MAX_PATH_LENGTH) { "A skill path may contain at most 240 characters." }
        }
    }

    private fun requireSameEntry(
        path: Path,
        initial: BasicFileAttributes,
    ) {
        require(path.toRealPath() == path) { "A skill folder cannot contain links or moved files." }
        val current = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        require(
            initial.fileKey() == current.fileKey() &&
                initial.isRegularFile == current.isRegularFile &&
                initial.isDirectory == current.isDirectory &&
                (!initial.isRegularFile || (initial.size() == current.size() && initial.lastModifiedTime() == current.lastModifiedTime())),
        ) { "A selected skill entry changed while being read." }
    }
}
