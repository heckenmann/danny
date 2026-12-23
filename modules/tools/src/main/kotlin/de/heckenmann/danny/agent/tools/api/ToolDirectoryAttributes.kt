/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.api

/** Grant-relative filesystem attributes exposed to the model. */
data class ToolDirectoryAttributes(
    /** Path relative to the explicitly granted root. */
    val path: String,
    /** Whether the addressed entry is a directory. */
    val directory: Boolean,
    /** File size in bytes when the entry is a regular file. */
    val sizeBytes: Long?,
    /** Filesystem owner principal when supported. */
    val owner: String?,
    /** Filesystem group principal when the POSIX view is supported. */
    val group: String?,
    /** Standard octal mode with a leading zero, excluding special bits. */
    val mode: String?,
    /** Nine standard POSIX permission characters when supported. */
    val permissions: String?,
    /** Whether the filesystem supplies an owner attribute. */
    val ownerSupported: Boolean,
    /** Whether the filesystem supplies standard POSIX permissions. */
    val posixPermissionsSupported: Boolean,
)
