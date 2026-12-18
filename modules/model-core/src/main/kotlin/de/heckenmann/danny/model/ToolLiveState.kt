/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.model

import kotlinx.serialization.Serializable

/**
 * Complete semantic execution snapshot, not an append command.
 * Status, deadline and progress replace their previous values; only explicit log entries form a log.
 * Log producers supply their retained entries in order, rather than converting status refreshes into logs.
 */
@Serializable
data class ToolLiveState(
    /** Execution whose live output should be updated. */
    val executionId: String,
    /** Snapshot version used to order updates for this execution. */
    val revision: Long,
    /** Current status text, separate from the retained log. */
    val status: String,
    /** Latest measurement, or null when no progress is reported. */
    val progress: ToolLiveProgress? = null,
    /** Deadline as Unix epoch milliseconds, or null when no countdown applies. */
    val deadlineEpochMillis: Long? = null,
    /** Retained log entries in the order supplied by the tool. */
    val logs: List<String> = emptyList(),
    /** Current tabular view, or null when there is no table. */
    val table: ToolLiveTable? = null,
    /** References to workspace artifacts produced by this execution. */
    val artifacts: List<ToolLiveArtifact> = emptyList(),
    /** Whether the snapshot represents the final execution state. */
    val terminal: Boolean = false,
    /** Measured samples available for rendering as numeric series. */
    val series: List<ToolLiveSeries> = emptyList(),
)

/** Measured progress, optionally including a known total and transfer rate. */
@Serializable
data class ToolLiveProgress(
    /** Work completed so far in the stated unit. */
    val current: Long,
    /** Expected total in the same unit, or null when it is unknown. */
    val total: Long? = null,
    /** Label for the measured unit, or empty for an unlabelled count. */
    val unit: String = "",
    /** Measured units completed per second, or null when unavailable. */
    val perSecond: Double? = null,
)

/** Bounded tabular values provided by a running tool. */
@Serializable
data class ToolLiveTable(
    /** Column headings in display order. */
    val columns: List<String>,
    /** Cell values in row order, aligned with the column headings. */
    val rows: List<List<String>>,
)

/** Server-managed artifact reference, never a client-fetched URL or embedded byte payload. */
@Serializable
data class ToolLiveArtifact(
    /** Server-issued workspace file identifier, rather than a URL. */
    val workspaceFileId: String,
    /** Display name for the artifact. */
    val label: String,
    /** Media type of the referenced file. */
    val mimeType: String,
)

/** Ordered measured samples; renderers may show a bounded numeric table without inventing data. */
@Serializable
data class ToolLiveSeries(
    /** Display name of this measurement series. */
    val label: String,
    /** Samples in the order in which the tool reports them. */
    val values: List<Double>,
    /** Measurement unit shared by the samples, or empty when unspecified. */
    val unit: String = "",
)
