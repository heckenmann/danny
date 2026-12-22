/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.nio.file.DirectoryStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SecureDirectoryStream
import java.nio.file.attribute.BasicFileAttributeView
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileAttributeView

/** An entry whose metadata is accessed without following its final symbolic link. */
internal interface DirectoryAttributeTarget {
    /** True when the entry is addressed relative to an open, securely traversed parent. */
    val securelyAnchored: Boolean

    /** Obtains the requested attribute view without following symbolic links. */
    fun <V : FileAttributeView> view(type: Class<V>): V?

    /** Reads bounded direct children through no-follow entry views. */
    fun <T : Any> children(
        limit: Int,
        read: (Path, DirectoryAttributeTarget) -> T?,
    ): List<T>
}

/** No-follow attribute view anchored to an open parent directory. */
private class SecureAttributeTarget(
    private val parent: SecureDirectoryStream<Path>,
    private val name: Path?,
) : DirectoryAttributeTarget {
    override val securelyAnchored = true

    override fun <V : FileAttributeView> view(type: Class<V>): V? =
        if (name == null) parent.getFileAttributeView(type) else parent.getFileAttributeView(name, type, NOFOLLOW_LINKS)

    override fun <T : Any> children(
        limit: Int,
        read: (Path, DirectoryAttributeTarget) -> T?,
    ): List<T> =
        if (name == null) {
            readChildren(parent, limit, read)
        } else {
            parent.newDirectoryStream(name, NOFOLLOW_LINKS).use { directory -> readChildren(directory, limit, read) }
        }

    private fun <T : Any> readChildren(
        directory: SecureDirectoryStream<Path>,
        limit: Int,
        read: (Path, DirectoryAttributeTarget) -> T?,
    ): List<T> =
        directory
            .asSequence()
            .take(limit)
            .mapNotNull { child ->
                read(child.fileName, SecureAttributeTarget(directory, child.fileName))
            }.toList()
}

/** Attribute view for providers without secure directory handles; used for inspection only. */
private class ReadOnlyAttributeTarget(
    private val path: Path,
) : DirectoryAttributeTarget {
    override val securelyAnchored = false

    override fun <V : FileAttributeView> view(type: Class<V>): V? {
        require(path.toRealPath() == path) { "ACCESS_DENIED: symbolic links are not supported for attributes" }
        return Files.getFileAttributeView(path, type, NOFOLLOW_LINKS)
    }

    override fun <T : Any> children(
        limit: Int,
        read: (Path, DirectoryAttributeTarget) -> T?,
    ): List<T> {
        require(path.toRealPath() == path) { "ACCESS_DENIED: symbolic links are not supported for attributes" }
        return Files.newDirectoryStream(path).use { directory: DirectoryStream<Path> ->
            directory
                .asSequence()
                .take(limit)
                .filterNot(Files::isSymbolicLink)
                .mapNotNull { child ->
                    read(child.fileName, ReadOnlyAttributeTarget(child))
                }.toList()
        }
    }
}

/**
 * Opens each ancestor from its already-open parent without following symbolic links.
 * Providers without secure directory operations may inspect but never mutate attributes.
 */
internal fun <T> withDirectoryAttributeTarget(
    path: Path,
    action: (DirectoryAttributeTarget) -> T,
): T {
    val volumeRoot = requireNotNull(path.root) { "INVALID_PATH: expected an authorized absolute directory entry" }
    return Files.newDirectoryStream(volumeRoot).use { volume ->
        if (volume is SecureDirectoryStream<Path>) {
            val names = if (path == volumeRoot) emptyList() else volumeRoot.relativize(path).toList()
            descendForAttributes(volume, names, 0, action)
        } else {
            action(ReadOnlyAttributeTarget(path)).also {
                require(path.toRealPath() == path) { "ACCESS_DENIED: directory entry changed during inspection" }
            }
        }
    }
}

/** Rejects a replaced or relocated anchored entry before attempting an attribute mutation. */
internal fun DirectoryAttributeTarget.requireCurrentEntry(path: Path) {
    val anchored = checkNotNull(view(BasicFileAttributeView::class.java)) { "UNSUPPORTED: no basic attribute view" }.readAttributes()
    val current = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
    checkNotNull(anchored.fileKey()) { "UNSUPPORTED: filesystem cannot establish entry identity" }
    require(!anchored.isSymbolicLink && !current.isSymbolicLink && anchored.fileKey() == current.fileKey()) {
        "ACCESS_DENIED: directory entry changed before mutation"
    }
}

private fun <T> descendForAttributes(
    directory: SecureDirectoryStream<Path>,
    names: List<Path>,
    index: Int,
    action: (DirectoryAttributeTarget) -> T,
): T =
    if (index >= names.lastIndex) {
        action(SecureAttributeTarget(directory, names.getOrNull(index)))
    } else {
        directory.newDirectoryStream(names[index], NOFOLLOW_LINKS).use { child ->
            descendForAttributes(child, names, index + 1, action)
        }
    }
