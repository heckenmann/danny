/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.roundToLong

private const val RATE_WINDOW_NANOS = 500_000_000L
private const val STALE_RATE_MILLIS = 3_000L
private const val NANOS_PER_SECOND = 1_000_000_000.0
private const val RATE_SAMPLE_WEIGHT = 0.3

/** A monotonic, smoothed rate that starts only after a measurable forward sample. */
internal class WorkspaceDownloadRate {
    private var initialBytes = 0L
    private var initialTime: Long? = null
    private var smoothed: Double? = null

    /** Samples an authoritative byte count without treating initial or reset bytes as transferred. */
    fun sample(
        bytes: Long,
        now: Long,
    ): Long? {
        val start = initialTime
        if (start == null || bytes < initialBytes) {
            smoothed = null
            initialTime = now
            initialBytes = bytes
            return null
        }
        val elapsed = now - start
        if (elapsed < RATE_WINDOW_NANOS) return estimate()
        if (bytes == initialBytes) return null
        val instantaneous = (bytes - initialBytes) * NANOS_PER_SECOND / elapsed
        smoothed = smoothed?.let { it + RATE_SAMPLE_WEIGHT * (instantaneous - it) } ?: instantaneous
        initialTime = now
        initialBytes = bytes
        return estimate()
    }

    /** Starts a new measurement after stalled or out-of-view progress. */
    fun reset() {
        initialTime = null
        smoothed = null
    }

    private fun estimate(): Long? = smoothed?.roundToLong()?.takeIf { it > 0 }
}

/** Hides speed when the transfer pauses, is no longer visible, or stops making progress. */
@Composable
internal fun rememberWorkspaceDownloadRate(download: WorkspaceDownload): Long? {
    val meter = remember(download.id, download.state) { WorkspaceDownloadRate() }
    var rate by remember(meter) { mutableStateOf<Long?>(null) }
    LaunchedEffect(meter, download.downloadedBytes) {
        if (download.state == WorkspaceDownloadState.DOWNLOADING) {
            rate = meter.sample(download.downloadedBytes, System.nanoTime())
            delay(STALE_RATE_MILLIS)
            meter.reset()
            rate = null
        }
    }
    return rate
}

/** Rounds estimates up and keeps the remaining time short enough for a compact file row. */
internal fun formatWorkspaceDownloadEta(
    remainingBytes: Long,
    rate: Long,
): String {
    val seconds = ceil(remainingBytes.toDouble() / rate)
    return when {
        seconds < 60 -> "${seconds.toLong()} s left"
        seconds < 3600 -> "${ceil(seconds / 60).toLong()} min left"
        else -> "${ceil(seconds / 3600).toLong()} h left"
    }
}
