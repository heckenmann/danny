/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import de.heckenmann.danny.config.DannyProfileDirectoryMigration
import de.heckenmann.danny.protocol.ProjectMetadata
import net.harawata.appdirs.AppDirs
import net.harawata.appdirs.AppDirsFactory
import java.nio.file.Path

/** Resolves client-owned bootstrap configuration before a Danny server is connected. */
internal object ClientConfigPathResolver {
    private const val BOOKMARK_FILE = "startup-servers.json"
    private const val CLIENT_CONFIG_ROOT_PROPERTY = "danny.client.config-root"

    private fun configuredConfigRoot(): String? =
        System.getProperty(CLIENT_CONFIG_ROOT_PROPERTY) ?: System.getProperty("visual-agent.client.config-root")

    /** Returns the current client-local server bookmark file. */
    fun bookmarkFile(): Path = resolveBookmarkFile(configuredConfigRoot())

    /** Resolves the bookmark file below an explicit client config root or the platform default. */
    fun resolveBookmarkFile(configuredRoot: String?): Path {
        val root =
            configuredRoot
                ?.trim()
                ?.takeIf(String::isNotEmpty)
                ?.let(Path::of)
                ?: Path.of(
                    AppDirsFactory.getInstance().getUserConfigDir(ProjectMetadata.PROFILE_NAME, null, ProjectMetadata.PROFILE_VENDOR),
                )
        return root.resolve(BOOKMARK_FILE).toAbsolutePath().normalize()
    }

    /** Migrates a distinct default client config directory before reading any bookmarks. */
    fun migrateDefaultConfig(
        configuredRoot: String? = configuredConfigRoot(),
        appDirs: AppDirs = AppDirsFactory.getInstance(),
    ) {
        if (!configuredRoot.isNullOrBlank()) return
        val legacyConfig =
            Path
                .of(
                    appDirs.getUserConfigDir(ProjectMetadata.LEGACY_PROFILE_NAME, null, ProjectMetadata.PROFILE_VENDOR),
                ).toAbsolutePath()
                .normalize()
        val legacyData =
            Path
                .of(
                    appDirs.getUserDataDir(ProjectMetadata.LEGACY_PROFILE_NAME, null, ProjectMetadata.PROFILE_VENDOR),
                ).toAbsolutePath()
                .normalize()
        // On shared config/data layouts, the bookmark is migrated by its store and H2 separately.
        if (legacyConfig == legacyData) return
        val target =
            Path
                .of(
                    appDirs.getUserConfigDir(ProjectMetadata.PROFILE_NAME, null, ProjectMetadata.PROFILE_VENDOR),
                ).toAbsolutePath()
                .normalize()
        DannyProfileDirectoryMigration(serverProfile = false).migrate(legacyConfig, target)
    }

    /** Returns the pre-#322 or shared-layout legacy bookmark location. */
    fun legacyBookmarkFile(): Path? {
        if (!configuredConfigRoot().isNullOrBlank()) return null
        return Path
            .of(AppDirsFactory.getInstance().getUserDataDir(ProjectMetadata.LEGACY_PROFILE_NAME, null, ProjectMetadata.PROFILE_VENDOR))
            .resolve(BOOKMARK_FILE)
            .toAbsolutePath()
            .normalize()
    }
}
