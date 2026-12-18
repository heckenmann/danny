/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.update

/** Asset selection result for one operating-system and package preference. */
internal data class ReleaseAssetSelection(
    /** The sole matching asset, or null if none or several match. */
    val selected: GitHubReleaseAsset?,
    /** Recognized assets matching the platform and package preference. */
    val matchingAssets: List<GitHubReleaseAsset>,
)

/** Selects assets using the names produced by the repository release workflow. */
internal object ReleaseAssetSelector {
    fun select(
        osName: String,
        architecture: String,
        packageType: String?,
        assets: List<GitHubReleaseAsset>,
    ): ReleaseAssetSelection {
        val expectedSuffixes = expectedSuffixes(osName, architecture, packageType)
        val assetsByName = assets.associateBy(GitHubReleaseAsset::name)
        val matching =
            expectedSuffixes.mapNotNull { suffix ->
                assetsByName["danny-$suffix"] ?: assetsByName["visual-agent-$suffix"]
            }
        return ReleaseAssetSelection(matching.singleOrNull(), matching)
    }

    private fun expectedSuffixes(
        osName: String,
        architecture: String,
        packageType: String?,
    ): List<String> {
        val normalizedPackage = packageType?.trim()?.lowercase()?.takeIf(String::isNotBlank)
        val platform = osName.lowercase()
        val arch = normalizeArchitecture(architecture)
        return when {
            platform.contains("mac") || platform.contains("darwin") -> macosNames(normalizedPackage, arch)
            platform.contains("win") -> windowsNames(normalizedPackage)
            platform.contains("linux") -> linuxNames(normalizedPackage)
            else -> throw IllegalArgumentException("Unsupported update platform: $osName")
        }
    }

    private fun windowsNames(packageType: String?): List<String> =
        when (packageType) {
            null -> listOf("windows.msi", "windows-x64-jar.jar")
            "windows-msi" -> listOf("windows.msi")
            "windows-jar", "platform-jar" -> listOf("windows-x64-jar.jar")
            else -> throw IllegalArgumentException("Unsupported Windows package type: $packageType")
        }

    private fun macosNames(
        packageType: String?,
        architecture: String,
    ): List<String> {
        val suffix = if (architecture == "arm64") "arm64" else "x64"
        return when (packageType) {
            null, "macos-dmg" -> listOf("macos-$suffix.dmg")
            "macos-jar", "platform-jar" -> listOf("macos-$suffix-jar.jar")
            else -> throw IllegalArgumentException("Unsupported macOS package type: $packageType")
        }
    }

    private fun linuxNames(packageType: String?): List<String> =
        when (packageType) {
            null -> listOf("linux-deb.deb", "linux-rpm.rpm", "linux-appimage.AppImage")
            "linux-deb" -> listOf("linux-deb.deb")
            "linux-rpm" -> listOf("linux-rpm.rpm")
            "linux-appimage" -> listOf("linux-appimage.AppImage")
            "linux-jar", "platform-jar" -> listOf("linux-x64-jar.jar")
            else -> throw IllegalArgumentException("Unsupported Linux package type: $packageType")
        }

    private fun normalizeArchitecture(value: String): String =
        when (value.lowercase()) {
            "aarch64", "arm64" -> "arm64"
            "x86_64", "amd64", "x64" -> "x64"
            else -> value.lowercase()
        }
}
