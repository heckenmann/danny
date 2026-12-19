/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Explicit desktop RPC arguments for DesktopWorkspaceCreateDirectory. */
@Serializable
data class DesktopWorkspaceCreateDirectory(
    /** Workspace-relative directory in which to create the new folder. */
    val parentDirectory: String,
    /** Name to give the new directory within its parent. */
    val name: String,
)

/** Explicit desktop RPC arguments for DesktopWorkspaceRename. */
@Serializable
data class DesktopWorkspaceRename(
    /** Stable identifier of the workspace entry to rename. */
    val id: String,
    /** Requested replacement name for the entry. */
    val requestedName: String,
)

/** Explicit desktop RPC arguments for DesktopWorkspaceDeleteDirectory. */
@Serializable
data class DesktopWorkspaceDeleteDirectory(
    /** Workspace-relative path of the directory to remove. */
    val relativePath: String,
    /** Whether to remove entries below the target directory as well. */
    val recursive: Boolean,
)
