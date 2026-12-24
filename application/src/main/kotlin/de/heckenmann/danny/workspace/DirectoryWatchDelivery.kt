/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.DirectoryChangeEvent

/** A detached batch keeps its exact source authority until the consumer is ready. */
internal class DirectoryWatchDelivery(
    /** Opaque grant scope used to select subscribers. */
    val grantId: String,
    private val events: List<DirectoryChangeEvent>,
    private val isCurrent: () -> Boolean,
) {
    /** Reject queued detail from a revoked or replaced owner before transport delivery. */
    fun currentEvents(): List<DirectoryChangeEvent> = if (isCurrent()) events else emptyList()
}
