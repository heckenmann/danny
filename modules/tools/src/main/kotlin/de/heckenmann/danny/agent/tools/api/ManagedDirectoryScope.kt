/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.api

/** Canonical directory scope for managed file reads, not a filesystem authorization. */
class ManagedDirectoryScope private constructor(
    /** Empty for workspace root, otherwise a slash-separated relative directory without a trailing slash. */
    val path: String,
) {
    /** Boundary-aware descendant match for metadata filtering. */
    fun contains(relativePath: String): Boolean = path.isEmpty() || relativePath.replace('\\', '/').startsWith("$path/")

    /** Express a selected descendant relative to the scope for a platform file matcher. */
    fun pathWithin(relativePath: String): String = relativePath.replace('\\', '/').removePrefix("$path/")

    /** Creates canonical directory scopes from model-facing tool parameters. */
    companion object {
        /** Accept one optional trailing separator without allowing absolute paths or traversal. */
        fun parse(input: String): ManagedDirectoryScope {
            val path = input.replace('\\', '/')
            if (path.isEmpty()) return ManagedDirectoryScope("")
            require(!path.startsWith('/') && path.none { it.isISOControl() || it == ':' }) {
                "Workspace path must be a relative directory"
            }
            val scope = path.removeSuffix("/")
            require(scope.split('/').none { it.isBlank() || it == "." || it == ".." }) {
                "Workspace path must be a relative directory"
            }
            return ManagedDirectoryScope(scope)
        }
    }
}
