/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.slf4j.LoggerFactory
import java.util.concurrent.TimeUnit

/** Shared, path-free diagnostics for interrupted grant observation, never one message per file or grant. */
internal val directoryWatchWarning = DirectoryWatchWarning()

/** Limits warnings across both filesystem owners and the dispatcher, even during concurrent failures. */
internal class DirectoryWatchWarning(
    private val nanoTime: () -> Long = System::nanoTime,
    private val emit: () -> Unit = {
        LoggerFactory.getLogger(DirectoryWatchWarning::class.java).warn(
            "Directory live updates were interrupted. Use Refresh if needed; check granted directory access if the problem persists.",
        )
    },
) {
    private var lastWarning: Long? = null

    /** Emits at most one generic warning in a 30-second monotonic window. */
    @Synchronized
    fun report() {
        val now = nanoTime()
        val previous = lastWarning
        if (previous != null && now - previous < TimeUnit.SECONDS.toNanos(30)) return
        lastWarning = now
        emit()
    }
}
