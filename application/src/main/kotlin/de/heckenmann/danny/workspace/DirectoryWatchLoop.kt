/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.DirectoryChangeEvent
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** Run the same retryable, cancellable observation loop on either filesystem owner. */
internal fun runDirectoryWatchLoop(
    grantId: String,
    root: Path,
    validateRoot: (Path) -> Unit,
    authorized: () -> Boolean,
    offer: (List<DirectoryChangeEvent>) -> Boolean,
    requireResync: () -> Unit,
) {
    fun live() = !Thread.currentThread().isInterrupted && authorized()
    var retrySeconds = 1L
    while (live()) {
        try {
            validateRoot(root)
            DirectoryWatchSource(grantId, root, ::live).use { source ->
                requireResync()
                if (!consumeWatchSource(source, ::live, offer) { retrySeconds = 1L }) return
                if (live()) directoryWatchWarning.report()
            }
        } catch (_: java.io.IOException) {
            if (live()) {
                directoryWatchWarning.report()
                requireResync()
            }
        } catch (_: SecurityException) {
            if (live()) {
                directoryWatchWarning.report()
                requireResync()
            }
        } catch (_: IllegalArgumentException) {
            if (live()) {
                directoryWatchWarning.report()
                requireResync()
            }
        }
        if (live()) TimeUnit.SECONDS.sleep(retrySeconds)
        retrySeconds = (retrySeconds * 2).coerceAtMost(30)
    }
}

// True means restart after overflow; false means this owner must stop.
private fun consumeWatchSource(
    source: DirectoryWatchSource,
    live: () -> Boolean,
    offer: (List<DirectoryChangeEvent>) -> Boolean,
    onProgress: () -> Unit,
): Boolean {
    while (live()) {
        val batch = source.poll()
        if (batch.isEmpty()) continue
        if (!live() || !offer(batch)) return false
        if (batch.any { it.relativePath == null }) return true
        onProgress()
    }
    return false
}
