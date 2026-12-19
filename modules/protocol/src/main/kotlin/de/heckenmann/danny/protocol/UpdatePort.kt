/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** User-selected parameters for an application update operation. */
@Serializable
data class UpdateRequest(
    /** Whether prereleases are eligible for the requested update operation. */
    val includePrerelease: Boolean = false,
    /** Requested installer format, when the caller specifies one. */
    val packageType: String? = null,
    /** Exact release tag selected by the caller, when applicable. */
    val releaseTag: String? = null,
    /** Exact release asset filename selected by the caller, when applicable. */
    val assetName: String? = null,
)

/** Asset metadata exposed to the desktop presentation. */
@Serializable
data class UpdateAsset(
    /** Filename used to identify the asset within its release. */
    val name: String,
    /** Size of the downloadable asset in bytes. */
    val sizeBytes: Long,
    /** Expected SHA-256 digest, when published for this asset. */
    val sha256: String?,
)

/** Current release information shown by the update settings. */
@Serializable
data class UpdateStatus(
    /** Version reported by the running application. */
    val currentVersion: String,
    /** Version of the latest eligible release, when one was found. */
    val latestVersion: String?,
    /** Git tag identifying the eligible release. */
    val releaseTag: String? = null,
    /** Whether an eligible update is available for this installation. */
    val updateAvailable: Boolean,
    /** Release channel used when checking for updates. */
    val channel: String,
    /** Display name of the eligible release, when supplied. */
    val releaseName: String?,
    /** Release notes suitable for showing in the update settings. */
    val releaseNotes: String?,
    /** URL of the eligible release page, when available. */
    val releaseUrl: String?,
    /** Asset selected for installation, if selection succeeded. */
    val selectedAsset: UpdateAsset?,
    /** Release assets presented as options to the desktop client. */
    val availableAssets: List<UpdateAsset>,
    /** User-facing description of a failed update check, if any. */
    val error: String? = null,
)

/** Result of a verified download staged outside the database and workspace. */
@Serializable
data class StagedUpdate(
    /** Opaque identifier used to install the previously verified download. */
    val stagedId: String,
    /** Application version contained in the staged asset. */
    val version: String,
    /** Metadata of the asset that was downloaded and verified. */
    val asset: UpdateAsset,
)

/** Result of staging an application update. */
@Serializable
data class UpdateDownloadResult(
    /** Verified staged download when staging succeeded. */
    val staged: StagedUpdate? = null,
    /** User-facing explanation when staging failed. */
    val error: String? = null,
)

/** Result of an explicit installation request. */
@Serializable
data class UpdateInstallResult(
    /** Whether the installer was launched, not whether installation finished. */
    val started: Boolean,
    /** User-facing explanation of the installation request outcome. */
    val message: String,
)

/** Toolkit-neutral boundary for application update operations. */
interface UpdatePort {
    /** Checks the configured GitHub release channel. */
    fun check(request: UpdateRequest): UpdateStatus

    /** Downloads and verifies the selected asset into a managed staging directory. */
    fun download(request: UpdateRequest): UpdateDownloadResult

    /** Starts installation of a previously verified staged asset. */
    fun install(stagedId: String): UpdateInstallResult
}
