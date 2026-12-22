/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_DELETE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import java.nio.file.WatchKey
import java.nio.file.WatchService
import java.nio.file.attribute.BasicFileAttributes

/** Owner-confined registrations for one canonical root and one live grant generation. */
internal class DirectoryWatchRegistrations(
    private val root: Path,
    private val watch: WatchService,
    private val capacity: Int,
    private val isAuthorized: () -> Boolean,
) {
    private val keys = LinkedHashMap<WatchKey, RegisteredDirectory>()

    private val rootFileKey: Any?

    init {
        require(root.isAbsolute && root == root.normalize())
        require(capacity > 0)
        val rootAttributes = Files.readAttributes(root, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        require(rootAttributes.isDirectory && root.toRealPath() == root) { "Watch root must be canonical" }
        rootFileKey = rootAttributes.fileKey()
    }

    /** Register a subtree without following symbolic links; false requires reconciliation. */
    fun registerTree(start: Path): Boolean {
        var complete = true
        if (!start.startsWith(root) || start != start.normalize() || !isAuthorized()) return false
        try {
            val startAttributes = Files.readAttributes(start, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            if (!matches(start, startAttributes.fileKey())) return false
            Files.walkFileTree(
                start,
                object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(
                        dir: Path,
                        attrs: BasicFileAttributes,
                    ): FileVisitResult {
                        if (register(dir, attrs.fileKey())) return FileVisitResult.CONTINUE
                        complete = false
                        return FileVisitResult.TERMINATE
                    }

                    override fun visitFileFailed(
                        file: Path,
                        exc: IOException,
                    ): FileVisitResult {
                        complete = false
                        return FileVisitResult.CONTINUE
                    }
                },
            )
        } catch (_: IOException) {
            return false
        } catch (_: SecurityException) {
            return false
        }
        return complete && keys.values.any { it.path == start } && isAuthorized()
    }

    /** Drop every key under a deleted or no-longer-reachable directory. */
    fun removeTree(path: Path) {
        val iterator = keys.iterator()
        while (iterator.hasNext()) {
            val (key, directory) = iterator.next()
            if (directory.path.startsWith(path)) {
                key.cancel()
                iterator.remove()
            }
        }
    }

    /** Reject events from an invalidated or relocated registration. */
    fun livePath(key: WatchKey): Path? {
        val registered = keys[key] ?: return null
        return registered.path.takeIf { key.isValid && matches(it, registered.fileKey) }
    }

    /** Release a stale registration without removing a replacement key for the same path. */
    fun removeKey(key: WatchKey) {
        keys.remove(key)
        key.cancel()
    }

    private fun register(
        path: Path,
        fileKey: Any?,
    ): Boolean {
        if (!matches(path, fileKey)) return false
        val existing = keys.entries.firstOrNull { it.value.path == path }
        if (existing != null && existing.key.isValid && existing.value.fileKey == fileKey) return true
        if (existing != null) {
            existing.key.cancel()
            keys.remove(existing.key)
        }
        if (keys.size == capacity) return false
        val key = path.register(watch, ENTRY_CREATE, ENTRY_MODIFY, ENTRY_DELETE)
        if (!matches(path, fileKey)) {
            key.cancel()
            keys.remove(key)
            return false
        }
        keys[key] = RegisteredDirectory(path, fileKey)
        return true
    }

    private fun matches(
        path: Path,
        fileKey: Any?,
    ): Boolean {
        if (!isAuthorized()) return false
        return try {
            val attrs = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            attrs.isDirectory &&
                attrs.fileKey() == fileKey &&
                path.toRealPath() == path &&
                Files.readAttributes(root, BasicFileAttributes::class.java, NOFOLLOW_LINKS).fileKey() == rootFileKey
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    /** Associates a native registration with its resolved directory identity. */
    private data class RegisteredDirectory(
        /** Canonical directory path for this watch key. */
        val path: Path,
        /** Optional filesystem identity used to detect replacement at the same path. */
        val fileKey: Any?,
    )
}
