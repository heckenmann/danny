/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.protocol.DirectoryFileAttributes
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributeView
import java.nio.file.attribute.FileOwnerAttributeView
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermissions

/** Shared filesystem-owner implementation of model-facing grant attributes. */
internal class DirectoryEntryAttributeAccess(
    private val root: Path,
    private val mode: DirectoryAccessMode,
    private val isAvailable: () -> Boolean,
) {
    /** Inspects a single non-symbolic regular file or directory. */
    fun stat(relativePath: String): DirectoryFileAttributes =
        directoryAttributeOperation {
            val path = resolve(relativePath, write = false)
            withDirectoryAttributeTarget(path) { target -> snapshot(path, target) }
        }

    /** Inspects up to the ordinary listing limit; never follows symbolic links. */
    fun list(relativePath: String): List<DirectoryFileAttributes> =
        directoryAttributeOperation {
            val directory = resolve(relativePath, write = false)
            withDirectoryAttributeTarget(directory) { target ->
                require(requireRegularEntry(target).isDirectory) { "INVALID_PATH: path is not a directory" }
                target
                    .children(MAX_ENTRIES) { name, child ->
                        val basic = basicAttributes(child)
                        if (basic.isSymbolicLink || !(basic.isDirectory || basic.isRegularFile)) {
                            null
                        } else {
                            snapshot(directory.resolve(name), child)
                        }
                    }.sortedBy(DirectoryFileAttributes::path)
            }
        }

    /** Updates only the standard owner/group/other permission bits. */
    fun setPermissions(
        relativePath: String,
        requestedMode: String,
    ): DirectoryFileAttributes {
        require(Regex("0[0-7]{3}").matches(requestedMode)) { "INVALID_MODE: expected four octal characters from 0000 to 0777" }
        val modeString =
            requestedMode
                .drop(1)
                .map { digit ->
                    val bits = digit.digitToInt()
                    "${if (bits and 4 != 0) 'r' else '-'}${if (bits and 2 != 0) 'w' else '-'}${if (bits and 1 != 0) 'x' else '-'}"
                }.joinToString("")
        val permissions = PosixFilePermissions.fromString(modeString)
        return mutate(relativePath) { target ->
            val view = target.view(PosixFileAttributeView::class.java)
            checkNotNull(view) { "UNSUPPORTED: this filesystem does not expose POSIX permission bits" }
            view.setPermissions(permissions)
        }
    }

    /** Resolves the owner through the filesystem and delegates without privilege escalation. */
    fun setOwner(
        relativePath: String,
        owner: String,
    ): DirectoryFileAttributes {
        require(owner.isNotBlank() && owner.length <= MAX_OWNER_LENGTH && owner.none { it.isISOControl() || it == '/' }) {
            "INVALID_PRINCIPAL: provide a valid filesystem user name"
        }
        return directoryAttributeOperation {
            resolve(relativePath, write = true)
            val principal = root.fileSystem.userPrincipalLookupService.lookupPrincipalByName(owner)
            mutate(relativePath) { target ->
                val view = target.view(FileOwnerAttributeView::class.java) ?: target.view(PosixFileAttributeView::class.java)
                checkNotNull(view) { "UNSUPPORTED: this filesystem does not expose file ownership" }
                view.owner = principal
            }
        }
    }

    private fun mutate(
        relativePath: String,
        apply: (DirectoryAttributeTarget) -> Unit,
    ): DirectoryFileAttributes =
        directoryAttributeOperation {
            val path = resolve(relativePath, write = true)
            withDirectoryAttributeTarget(path) { target ->
                require(target.securelyAnchored) { "UNSUPPORTED: this filesystem has no secure no-follow attribute mutation" }
                require(resolve(relativePath, write = true) == path) { "ACCESS_DENIED: directory entry changed" }
                requireRegularEntry(target)
                target.requireCurrentEntry(path)
                apply(target)
                snapshot(path, target)
            }
        }

    private fun resolve(
        value: String,
        write: Boolean,
    ): Path {
        require(isAvailable()) { "ACCESS_DENIED: granted directory is unavailable or its root changed" }
        if (write) require(mode == DirectoryAccessMode.READ_WRITE) { "ACCESS_DENIED: directory is read-only" }
        DirectoryGrantPathPolicy().requireSafePathText(value)
        require(value.none { it.isISOControl() }) { "INVALID_PATH: control characters are not permitted" }
        require('\\' !in value && !Regex("^[A-Za-z]:").containsMatchIn(value)) { "INVALID_PATH: use a grant-relative path" }
        val relative = root.fileSystem.getPath(value.ifBlank { "." })
        require(!relative.isAbsolute && relative.none { it.toString() == ".." }) {
            "INVALID_PATH: use a grant-relative path without traversal"
        }
        val path = root.resolve(relative).normalize()
        require(path.startsWith(root)) { "ACCESS_DENIED: path escapes granted directory" }
        if (write) require(path != root) { "ACCESS_DENIED: grant root attributes cannot be changed" }
        require(path.toRealPath() == path && root.toRealPath() == root) { "ACCESS_DENIED: symbolic links are not supported for attributes" }
        return path
    }

    private fun snapshot(
        path: Path,
        target: DirectoryAttributeTarget,
    ): DirectoryFileAttributes {
        val basic = requireRegularEntry(target)
        val posix = target.view(PosixFileAttributeView::class.java)?.readAttributes()
        require(posix == null || (!posix.isSymbolicLink && posix.fileKey() == basic.fileKey())) {
            "ACCESS_DENIED: directory entry changed during attribute inspection"
        }
        val ownerView = if (posix == null) target.view(FileOwnerAttributeView::class.java) else null
        val permissions = posix?.permissions()?.let(PosixFilePermissions::toString)
        return DirectoryFileAttributes(
            path = relative(path),
            directory = basic.isDirectory,
            sizeBytes = if (basic.isRegularFile) basic.size() else null,
            owner = posix?.owner()?.name ?: ownerView?.owner?.name,
            group = posix?.group()?.name,
            mode = permissions?.let(::octal),
            permissions = permissions,
            ownerSupported = posix != null || ownerView != null,
            posixPermissionsSupported = posix != null,
        )
    }

    private fun basicAttributes(target: DirectoryAttributeTarget) =
        checkNotNull(target.view(BasicFileAttributeView::class.java)) { "UNSUPPORTED: no basic attribute view" }.readAttributes()

    private fun requireRegularEntry(target: DirectoryAttributeTarget) =
        basicAttributes(target).also { basic ->
            require(!basic.isSymbolicLink && (basic.isRegularFile || basic.isDirectory)) {
                "ACCESS_DENIED: only regular files and directories support attribute operations"
            }
        }

    private fun relative(path: Path): String = root.relativize(path).joinToString("/")

    private fun octal(permissions: String): String =
        "0" +
            permissions.chunked(3).joinToString("") { group ->
                group.mapIndexed { index, character -> if (character != '-') 1 shl (2 - index) else 0 }.sum().toString()
            }

    private companion object {
        const val MAX_ENTRIES = 1_000
        const val MAX_OWNER_LENGTH = 256
    }
}
