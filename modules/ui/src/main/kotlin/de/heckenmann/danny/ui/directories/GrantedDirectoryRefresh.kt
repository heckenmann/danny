/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.directories

import de.heckenmann.danny.protocol.DirectoryChangeEvent

/** Only a direct child, the displayed folder, an ancestor or a grant-wide reconciliation affects this listing. */
internal fun DirectoryChangeEvent.affectsDirectory(
    grantId: String,
    relativeDirectory: String,
): Boolean {
    if (this.grantId != grantId) return false
    val path = relativePath ?: return true
    return path == relativeDirectory || path.substringBeforeLast('/', "") == relativeDirectory || relativeDirectory.startsWith("$path/")
}
