/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import de.heckenmann.danny.protocol.v1.DesktopDirectoryChange
import de.heckenmann.danny.protocol.v1.DesktopDirectoryChangeBatch
import de.heckenmann.danny.protocol.v1.DesktopDirectoryChangeKind
import de.heckenmann.danny.protocol.v1.DesktopDirectoryChangeKind.DESKTOP_DIRECTORY_CHANGE_KIND_CREATED
import de.heckenmann.danny.protocol.v1.DesktopDirectoryChangeKind.DESKTOP_DIRECTORY_CHANGE_KIND_DELETED
import de.heckenmann.danny.protocol.v1.DesktopDirectoryChangeKind.DESKTOP_DIRECTORY_CHANGE_KIND_MODIFIED
import de.heckenmann.danny.protocol.v1.DesktopDirectoryChangeKind.DESKTOP_DIRECTORY_CHANGE_KIND_RECONCILE

/** Maximum distinct change paths sent together for one grant. */
const val DIRECTORY_WATCH_BATCH_LIMIT = 256

/** Encodes one complete grant-scoped notification, preserving a pathless reconciliation. */
fun List<DirectoryChangeEvent>.toDirectoryChangeBatch(): DesktopDirectoryChangeBatch {
    require(isNotEmpty()) { "Directory change batch must not be empty" }
    validateDirectoryBatch(first().grantId)
    return DesktopDirectoryChangeBatch
        .newBuilder()
        .addAllChanges(map(DirectoryChangeEvent::toWire))
        .build()
}

/** Validates the whole notification before handing any detail to the subscribed consumer. */
fun DesktopDirectoryChangeBatch.toDirectoryChanges(expectedGrantId: String): List<DirectoryChangeEvent> {
    require(changesCount in 1..DIRECTORY_WATCH_BATCH_LIMIT) { "Invalid directory change batch size" }
    return changesList.map(DesktopDirectoryChange::toDomain).also { it.validateDirectoryBatch(expectedGrantId) }
}

private fun List<DirectoryChangeEvent>.validateDirectoryBatch(expectedGrantId: String) {
    require(size in 1..DIRECTORY_WATCH_BATCH_LIMIT) { "Invalid directory change batch size" }
    require(all { it.grantId == expectedGrantId }) { "Directory change does not match the subscription" }
    require(size == 1 || none { it.kind == DirectoryChangeKind.OVERFLOW }) { "Reconciliation must be delivered separately" }
}

private fun DirectoryChangeEvent.toWire(): DesktopDirectoryChange =
    DesktopDirectoryChange
        .newBuilder()
        .setGrantId(grantId)
        .setKind(kind.toWire())
        .apply { this@toWire.relativePath?.let(::setRelativePath) }
        .build()

private fun DirectoryChangeKind.toWire(): DesktopDirectoryChangeKind =
    when (this) {
        DirectoryChangeKind.CREATED -> DESKTOP_DIRECTORY_CHANGE_KIND_CREATED
        DirectoryChangeKind.MODIFIED -> DESKTOP_DIRECTORY_CHANGE_KIND_MODIFIED
        DirectoryChangeKind.DELETED -> DESKTOP_DIRECTORY_CHANGE_KIND_DELETED
        DirectoryChangeKind.OVERFLOW -> DESKTOP_DIRECTORY_CHANGE_KIND_RECONCILE
    }

private fun DesktopDirectoryChange.toDomain(): DirectoryChangeEvent =
    DirectoryChangeEvent(
        grantId = grantId,
        relativePath = relativePath.takeIf { hasRelativePath() },
        kind =
            when (kind) {
                DESKTOP_DIRECTORY_CHANGE_KIND_CREATED -> DirectoryChangeKind.CREATED
                DESKTOP_DIRECTORY_CHANGE_KIND_MODIFIED -> DirectoryChangeKind.MODIFIED
                DESKTOP_DIRECTORY_CHANGE_KIND_DELETED -> DirectoryChangeKind.DELETED
                DESKTOP_DIRECTORY_CHANGE_KIND_RECONCILE -> DirectoryChangeKind.OVERFLOW
                else -> throw IllegalArgumentException("Unrecognized directory change kind")
            },
    )
