/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import java.nio.file.Path

/** One application that the desktop has registered for a client-local file. */
internal data class DesktopWorkspaceAssociation(
    /** Opaque platform identity resolved and rechecked by the adapter. */
    val id: String,
    /** Localized display name, independent of the platform identity. */
    val name: String,
)

/** Desktop association lookups and one-file launch calls; no user-supplied commands. */
internal interface DesktopWorkspaceAssociations {
    fun forFile(file: Path): List<DesktopWorkspaceAssociation>

    fun launch(
        file: Path,
        choice: DesktopWorkspaceAssociation,
    ): Boolean
}
