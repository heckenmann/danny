/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.config

import de.heckenmann.danny.protocol.ProjectMetadata
import net.harawata.appdirs.AppDirs
import net.harawata.appdirs.AppDirsFactory
import org.springframework.core.env.Environment
import java.nio.file.Path

/** Resolves the server-owned data root before the Spring persistence context starts. */
internal object ServerDataPathResolver {
    private const val SERVER_DIRECTORY = "server"
    internal const val DATABASE_FILE = "danny.db"

    private fun Environment.databaseOverride(): String? = getProperty("danny.db.path")?.trim()?.takeIf(String::isNotEmpty)

    /** Returns the server database path selected by explicit overrides or the platform default. */
    fun databasePath(
        environment: Environment,
        appDirs: AppDirs = AppDirsFactory.getInstance(),
    ): String {
        environment
            .databaseOverride()
            ?.let { return validateExplicitDatabasePath(it) }
        val root = serverDataRoot(environment, appDirs)
        return root.resolve(DATABASE_FILE).normalize().toString()
    }

    /**
     * Resolves the stable server-owned data root independently from the database engine.
     *
     * An explicit database file still determines the root for compatibility with existing
     * deployments. New persistence adapters should depend on this root rather than parsing the
     * database connection string.
     */
    fun serverDataRoot(
        environment: Environment,
        appDirs: AppDirs = AppDirsFactory.getInstance(),
    ): Path {
        environment
            .databaseOverride()
            ?.let { return dataRootForDatabasePath(it) }
        return environment
            .getProperty("danny.server.data-root")
            ?.trim()
            ?.takeIf(String::isNotEmpty)
            ?.let { configuredRoot ->
                Path.of(configuredRoot).also {
                    require(it.isAbsolute) {
                        "danny.server.data-root must be an absolute path"
                    }
                }
            }
            ?: serverDataRoot(appDirs.getUserDataDir(ProjectMetadata.PROFILE_NAME, null, ProjectMetadata.PROFILE_VENDOR))
    }

    /** Returns the platform-specific, per-user root for server-owned durable data. */
    fun defaultServerDataRoot(appDirs: AppDirs = AppDirsFactory.getInstance()): Path =
        serverDataRoot(appDirs.getUserDataDir(ProjectMetadata.PROFILE_NAME, null, ProjectMetadata.PROFILE_VENDOR))

    /** Resolves default profile locations so application data remains private. */
    fun protectedDefaultProfileRoots(appDirs: AppDirs = AppDirsFactory.getInstance()): Set<Path> =
        setOf(
            Path.of(appDirs.getUserDataDir(ProjectMetadata.PROFILE_NAME, null, ProjectMetadata.PROFILE_VENDOR)),
            Path.of(appDirs.getUserConfigDir(ProjectMetadata.PROFILE_NAME, null, ProjectMetadata.PROFILE_VENDOR)),
        )

    /** Adds the server namespace to an already resolved platform user-data directory. */
    internal fun serverDataRoot(userDataDirectory: String): Path =
        Path
            .of(userDataDirectory)
            .resolve(SERVER_DIRECTORY)
            .toAbsolutePath()
            .normalize()

    /** Resolves a server data root from an explicit database path. */
    internal fun dataRootForDatabasePath(databasePath: String): Path {
        val path =
            databasePath
                .removePrefix("jdbc:h2:file:")
                .substringBefore(';')
        if (databasePath.startsWith("jdbc:h2:mem:")) {
            return Path
                .of(System.getProperty("java.io.tmpdir"))
                .resolve("danny-memory-${ProcessHandle.current().pid()}")
                .toAbsolutePath()
                .normalize()
        }
        val databaseFile = Path.of(path).toAbsolutePath().normalize()
        return requireNotNull(databaseFile.parent) { "The database path must have a parent directory" }
    }

    private fun validateExplicitDatabasePath(path: String): String {
        if (path.startsWith("jdbc:h2:mem:")) {
            return path
        }
        if (path.startsWith("jdbc:h2:file:")) {
            val h2Path = path.removePrefix("jdbc:h2:file:").substringBefore(';')
            require(
                Path.of(h2Path).isAbsolute,
            ) { "danny.db.path must use an absolute H2 file path" }
            return path
        }
        require(!path.startsWith("jdbc:")) { "danny.db.path must use an absolute path or an H2 JDBC URL" }
        require(Path.of(path).isAbsolute) { "danny.db.path must be an absolute path" }
        return path
    }
}
