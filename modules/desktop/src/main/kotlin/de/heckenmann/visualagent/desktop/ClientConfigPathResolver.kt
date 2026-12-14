package de.heckenmann.visualagent.desktop

import de.heckenmann.visualagent.config.DannyProfileDirectoryMigration
import net.harawata.appdirs.AppDirs
import net.harawata.appdirs.AppDirsFactory
import java.nio.file.Path

/** Resolves client-owned bootstrap configuration before a Visual Agent server is connected. */
internal object ClientConfigPathResolver {
    private const val APPLICATION_NAME = "Danny"
    private const val LEGACY_APPLICATION_NAME = "Visual Agent"
    private const val VENDOR_NAME = "de.heckenmann"
    private const val BOOKMARK_FILE = "startup-servers.json"
    private const val CLIENT_CONFIG_ROOT_PROPERTY = "visual-agent.client.config-root"

    /** Returns the current client-local server bookmark file. */
    fun bookmarkFile(): Path = resolveBookmarkFile(System.getProperty(CLIENT_CONFIG_ROOT_PROPERTY))

    /** Resolves the bookmark file below an explicit client config root or the platform default. */
    fun resolveBookmarkFile(configuredRoot: String?): Path {
        val root =
            configuredRoot
                ?.trim()
                ?.takeIf(String::isNotEmpty)
                ?.let(Path::of)
                ?: Path.of(AppDirsFactory.getInstance().getUserConfigDir(APPLICATION_NAME, null, VENDOR_NAME))
        return root.resolve(BOOKMARK_FILE).toAbsolutePath().normalize()
    }

    /** Migrates a distinct default client config directory before reading any bookmarks. */
    fun migrateDefaultConfig(
        configuredRoot: String? = System.getProperty(CLIENT_CONFIG_ROOT_PROPERTY),
        appDirs: AppDirs = AppDirsFactory.getInstance(),
    ) {
        if (!configuredRoot.isNullOrBlank()) return
        val legacyConfig = Path.of(appDirs.getUserConfigDir(LEGACY_APPLICATION_NAME, null, VENDOR_NAME)).toAbsolutePath().normalize()
        val legacyData = Path.of(appDirs.getUserDataDir(LEGACY_APPLICATION_NAME, null, VENDOR_NAME)).toAbsolutePath().normalize()
        // On shared config/data layouts, the bookmark is migrated by its store and H2 separately.
        if (legacyConfig == legacyData) return
        val target = Path.of(appDirs.getUserConfigDir(APPLICATION_NAME, null, VENDOR_NAME)).toAbsolutePath().normalize()
        DannyProfileDirectoryMigration().migrate(legacyConfig, target)
    }

    /** Returns the pre-#322 or shared-layout legacy bookmark location. */
    fun legacyBookmarkFile(): Path? {
        if (!System.getProperty(CLIENT_CONFIG_ROOT_PROPERTY).isNullOrBlank()) return null
        return Path
            .of(AppDirsFactory.getInstance().getUserDataDir(LEGACY_APPLICATION_NAME, null, VENDOR_NAME))
            .resolve(BOOKMARK_FILE)
            .toAbsolutePath()
            .normalize()
    }
}
