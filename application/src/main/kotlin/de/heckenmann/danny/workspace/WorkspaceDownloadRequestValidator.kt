/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.net.URI
import java.nio.file.Path
import kotlin.io.path.createDirectories

/** Validates remote download sources and resolves destinations inside the managed workspace. */
internal class WorkspaceDownloadRequestValidator(
    private val workspaceRoot: () -> Path,
) {
    fun normalize(request: WorkspaceDownloadRequest): WorkspaceDownloadTarget {
        val source = parseSource(request.source)
        val remotePath = source.path.trim()
        require(remotePath.isNotBlank()) { "Remote source path is missing" }
        val root = workspaceRoot().toAbsolutePath().normalize()
        val directory = resolveDirectory(root, request.directory)
        val requestedName = request.filename?.let(::validateFileName) ?: deriveFileName(remotePath)
        return WorkspaceDownloadTarget(source, directory, requestedName)
    }

    private fun parseSource(raw: String): URI {
        val source = runCatching { URI(raw.trim()) }.getOrNull() ?: throw IllegalArgumentException("Remote source is invalid")
        require(source.scheme?.lowercase() in SUPPORTED_SCHEMES) { "Download protocol is not supported" }
        require(source.fragment == null) { "Remote source fragments are not supported" }
        require(source.host.isNullOrBlank().not()) { "Remote source host is missing" }
        require(!hasDownloadCredentialQuery(source.rawQuery)) { "Credentials are not accepted in a remote source" }
        if (source.scheme.equals("http", true) || source.scheme.equals("https", true) || source.scheme.equals("ftp", true)) {
            require(source.userInfo == null) { "Credentials are not accepted in a remote source" }
        } else {
            require(source.userInfo?.contains(':') != true) { "Passwords are not accepted in a remote source" }
        }
        return source
    }

    private fun resolveDirectory(
        root: Path,
        requested: String?,
    ): Path {
        val value = requested?.trim().orEmpty().ifBlank { DEFAULT_DIRECTORY }
        val normalized = value.replace('\\', '/')
        val path = Path.of(normalized)
        require(!path.isAbsolute && normalized.isNotBlank()) { "Download directory must be workspace-relative" }
        val segments = normalized.split('/').filter { it.isNotBlank() }
        require(segments.none { it == ".." || it == "." }) { "Download directory traversal is not allowed" }
        val directory = root.resolve(normalized).normalize()
        require(directory.startsWith(root)) { "Download directory escapes the workspace" }
        directory.createDirectories()
        require(directory.toRealPath().startsWith(root.toRealPath())) { "Download directory escapes the workspace" }
        return directory
    }

    private fun validateFileName(raw: String): String {
        val value = raw.trim()
        require(value.isNotBlank() && value != "." && value != "..") { "Download filename is invalid" }
        require('/' !in value && '\\' !in value && '\u0000' !in value) { "Download filename must not contain a path" }
        return WorkspaceFilePaths.safeFileName(value)
    }

    private fun deriveFileName(remotePath: String): String =
        validateFileName(remotePath.substringAfterLast('/').ifBlank { DEFAULT_FILE_NAME })

    private companion object {
        const val DEFAULT_DIRECTORY = "downloads"
        const val DEFAULT_FILE_NAME = "download"
        val SUPPORTED_SCHEMES = setOf("http", "https", "ftp", "sftp", "scp")
    }
}
