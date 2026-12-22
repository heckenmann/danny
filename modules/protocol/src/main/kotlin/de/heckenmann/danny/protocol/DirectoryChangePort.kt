/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.coroutines.flow.Flow

/** Desktop subscription to authorized changes for a single directory grant. */
fun interface DirectoryChangePort {
    /** Open a cold stream and cancel the subscription when collection ends. */
    fun watchDirectoryChanges(grantId: String): Flow<List<DirectoryChangeEvent>>
}
