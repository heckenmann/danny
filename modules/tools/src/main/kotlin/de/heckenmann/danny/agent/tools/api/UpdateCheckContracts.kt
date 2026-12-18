/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.api

/** Request parameters for an application update check. */
data class UpdateCheckRequest(
    /** Whether to include prereleases in the search for updates. */
    val includePrerelease: Boolean = false,
    /** Requested package format for asset selection, when specified. */
    val packageType: String? = null,
)

/** Public release asset metadata safe to return to the model. */
data class UpdateAssetInfo(
    /** File name published with the release. */
    val name: String,
    /** Size of the published file in bytes. */
    val sizeBytes: Long,
    /** Digest supplied for the release asset, if present. */
    val digest: String?,
)

/** Result of comparing the running application with a GitHub release. */
data class UpdateCheckResult(
    /** Version of the running application. */
    val currentVersion: String,
    /** Version found in the release channel, if a release was found. */
    val latestVersion: String?,
    /** Git tag for the matching release, when available. */
    val releaseTag: String? = null,
    /** Whether the matching release is newer than the running application. */
    val updateAvailable: Boolean,
    /** Release channel checked for an update. */
    val channel: String,
    /** Display title of the matching release, if present. */
    val releaseName: String?,
    /** Release description supplied by the publisher, if present. */
    val releaseNotes: String?,
    /** Link to the GitHub release page, if available. */
    val releaseUrl: String?,
    /** Published timestamp reported by GitHub, if available. */
    val publishedAt: String?,
    /** Release asset selected for the requested package, if one matches. */
    val selectedAsset: UpdateAssetInfo?,
    /** Public file metadata for the matching release assets. */
    val availableAssets: List<UpdateAssetInfo>,
)

/** Application boundary used by the model-facing update check tool. */
fun interface UpdateCheckPort {
    /** Check the configured release channel for an available application update. */
    fun check(request: UpdateCheckRequest): UpdateCheckResult
}
