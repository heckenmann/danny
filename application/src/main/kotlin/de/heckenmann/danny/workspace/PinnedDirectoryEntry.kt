/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import jnr.constants.platform.OpenFlags
import jnr.ffi.LibraryLoader
import jnr.posix.POSIX
import jnr.posix.POSIXFactory
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** POSIX operation missing from the jnr-posix facade. */
interface DirectoryOpenAt {
    /** Opens one child relative to an already open directory. */
    fun openat(
        directory: Int,
        name: String,
        flags: Int,
    ): Int
}

/** Pins the authorized inode until an attribute mutation completes. */
internal class PinnedDirectoryEntry private constructor(
    private val posix: POSIX,
    private val descriptor: Int,
    private val device: Long,
    private val inode: Long,
) : AutoCloseable {
    /** Rejects a path whose current entry is no longer the pinned inode. */
    fun requireCurrent(path: Path) {
        val attributes = Files.readAttributes(path, "unix:dev,ino", NOFOLLOW_LINKS)
        require((attributes["dev"] as Number).toLong() == device && (attributes["ino"] as Number).toLong() == inode) {
            "ACCESS_DENIED: directory entry changed before or during mutation"
        }
    }

    /** Applies mode bits to the open inode, never a later occupant of its name. */
    fun setPermissions(mode: Int) {
        check(posix.fchmod(descriptor, mode) == 0) { "ACCESS_DENIED: filesystem rejected permission change" }
    }

    /** Applies ownership to the open inode without changing its group. */
    fun setOwner(owner: String) {
        val uid = synchronized(ownerLookupLock) { posix.getpwnam(owner)?.uid }
        requireNotNull(uid) { "UNKNOWN_PRINCIPAL: the filesystem could not resolve the requested user" }
        check(uid in 0..Int.MAX_VALUE.toLong()) { "UNSUPPORTED: owner identifier is out of range" }
        check(posix.fchown(descriptor, uid.toInt(), -1) == 0) { "ACCESS_DENIED: filesystem rejected owner change" }
    }

    override fun close() {
        posix.close(descriptor)
    }

    companion object {
        private val ownerLookupLock = Any()

        /** Traverses without following links and retains the final descriptor. */
        fun open(path: Path): PinnedDirectoryEntry {
            check(path.fileSystem == FileSystems.getDefault()) { "UNSUPPORTED: filesystem has no native descriptor support" }
            val os = System.getProperty("os.name").lowercase()
            check(os.startsWith("linux") || os.startsWith("mac")) { "UNSUPPORTED: platform has no safe attribute mutation" }
            val posix = POSIXFactory.getNativePOSIX() ?: error("UNSUPPORTED: native POSIX operations are unavailable")
            val openAt = LibraryLoader.create(DirectoryOpenAt::class.java).load(POSIXFactory.STANDARD_C_LIBRARY_NAME)
            val common = OpenFlags.O_RDONLY.intValue() or OpenFlags.O_NOFOLLOW.intValue() or OpenFlags.O_CLOEXEC.intValue()
            val directoryFlags = common or OpenFlags.O_DIRECTORY.intValue()
            var descriptor = posix.open(path.root.toString(), directoryFlags, 0)
            check(descriptor >= 0) { "ACCESS_DENIED: cannot open filesystem root" }
            try {
                val names = path.root.relativize(path).toList()
                names.forEachIndexed { index, name ->
                    val flags = if (index == names.lastIndex) common or OpenFlags.O_NONBLOCK.intValue() else directoryFlags
                    val child = openAt.openat(descriptor, name.toString(), flags)
                    check(child >= 0) { "ACCESS_DENIED: cannot safely open directory entry" }
                    posix.close(descriptor)
                    descriptor = child
                }
                val stat = posix.allocateStat()
                check(posix.fstat(descriptor, stat) == 0) { "IO_ERROR: cannot inspect open directory entry" }
                require(stat.isFile || stat.isDirectory) { "ACCESS_DENIED: only regular files and directories are supported" }
                return PinnedDirectoryEntry(posix, descriptor, stat.dev(), stat.ino()).also { it.requireCurrent(path) }
            } catch (failure: Throwable) {
                posix.close(descriptor)
                throw failure
            }
        }
    }
}
