/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Filesystem-owner metadata for a single explicitly granted entry, without host paths. */
@Serializable
data class DirectoryFileAttributes(
    /** Path relative to the granted directory. */
    val path: String,
    /** Whether the entry is a directory. */
    val directory: Boolean,
    /** File size in bytes when the entry is a regular file. */
    val sizeBytes: Long?,
    /** Filesystem owner principal, if an owner view is supported. */
    val owner: String?,
    /** Filesystem group principal, if a POSIX view is supported. */
    val group: String?,
    /** Standard three permission digits with a leading zero, excluding special bits. */
    val mode: String?,
    /** Standard nine-character POSIX permission string, if supported. */
    val permissions: String?,
    /** Whether the filesystem supplies an owner attribute. */
    val ownerSupported: Boolean,
    /** Whether the filesystem supplies standard POSIX permissions. */
    val posixPermissionsSupported: Boolean,
)
