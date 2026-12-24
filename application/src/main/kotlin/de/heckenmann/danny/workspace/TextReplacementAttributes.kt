/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.DosFileAttributeView
import java.nio.file.attribute.PosixFileAttributeView

/** Keeps an unpublished replacement's access controls equivalent to the displaced original's. */
internal fun preserveTextReplacementAccess(
    original: Path,
    staged: Path,
) {
    require(Files.isRegularFile(original, NOFOLLOW_LINKS) && Files.isRegularFile(staged, NOFOLLOW_LINKS)) {
        "WRITE_CONFLICT: expected regular replacement files"
    }
    val posix = Files.getFileAttributeView(original, PosixFileAttributeView::class.java, NOFOLLOW_LINKS)
    val acl = Files.getFileAttributeView(original, AclFileAttributeView::class.java, NOFOLLOW_LINKS)
    require(posix != null || acl != null) { "WRITE_UNAVAILABLE: cannot preserve file access controls on this filesystem" }
    if (posix != null) {
        requireVerifiablePosixAccess(original)
        requireVerifiablePosixAccess(staged)
        preservePosixAccess(posix, staged)
    }
    if (acl != null) preserveAclAccess(acl, staged)
    val dos = Files.getFileAttributeView(original, DosFileAttributeView::class.java, NOFOLLOW_LINKS)
    if (dos != null) preserveDosFlags(dos, staged)
}

private fun preservePosixAccess(
    original: PosixFileAttributeView,
    staged: Path,
) {
    val expected = original.readAttributes()
    val destination = requireNotNull(Files.getFileAttributeView(staged, PosixFileAttributeView::class.java, NOFOLLOW_LINKS))
    val existing = destination.readAttributes()
    if (existing.owner() != expected.owner()) destination.owner = expected.owner()
    if (existing.group() != expected.group()) destination.setGroup(expected.group())
    destination.setPermissions(expected.permissions())
    val actual = destination.readAttributes()
    require(actual.owner() == expected.owner() && actual.group() == expected.group() && actual.permissions() == expected.permissions()) {
        "WRITE_UNAVAILABLE: replacement access controls could not be verified"
    }
}

private fun preserveAclAccess(
    original: AclFileAttributeView,
    staged: Path,
) {
    val destination = requireNotNull(Files.getFileAttributeView(staged, AclFileAttributeView::class.java, NOFOLLOW_LINKS))
    val owner = original.owner
    if (destination.owner != owner) destination.owner = owner
    val entries = original.acl
    destination.acl = entries
    require(destination.owner == owner && destination.acl == entries) {
        "WRITE_UNAVAILABLE: replacement access list could not be verified"
    }
}

private fun preserveDosFlags(
    original: DosFileAttributeView,
    staged: Path,
) {
    val flags = original.readAttributes()
    require(!flags.isReadOnly) { "ACCESS_DENIED: destination is read-only" }
    val destination = requireNotNull(Files.getFileAttributeView(staged, DosFileAttributeView::class.java, NOFOLLOW_LINKS))
    val previous = destination.readAttributes()
    if (previous.isHidden != flags.isHidden) destination.setHidden(flags.isHidden)
    if (previous.isSystem != flags.isSystem) destination.setSystem(flags.isSystem)
    if (previous.isArchive != flags.isArchive) destination.setArchive(flags.isArchive)
}

private fun requireVerifiablePosixAccess(path: Path) {
    val mode = Files.getAttribute(path, "unix:mode", NOFOLLOW_LINKS) as Int
    require(mode and 0xE00 == 0) { "WRITE_UNAVAILABLE: special permission bits cannot be preserved" }
    val os = System.getProperty("os.name").orEmpty()
    when {
        os.equals("Linux", ignoreCase = true) -> requirePlainLinuxAccess(path)
        os.startsWith("Mac", ignoreCase = true) || os.equals("Darwin", ignoreCase = true) -> requirePlainMacAccess(path)
        else -> throw IllegalArgumentException("WRITE_UNAVAILABLE: extended POSIX access controls cannot be verified on this platform")
    }
}
