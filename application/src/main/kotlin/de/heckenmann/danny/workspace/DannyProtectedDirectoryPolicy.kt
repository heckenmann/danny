/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.branding.APP_NAME
import de.heckenmann.danny.config.ServerDataPathResolver
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path

/**
 * Rejects directory grants that would expose Danny's own configuration or data.
 *
 * Neither the current profile nor the retained legacy profile may overlap a granted root.
 */
@Service
class DannyProtectedDirectoryPolicy
    internal constructor(
        private val serverDataRoot: Path,
        private val defaultProfileRoots: Set<Path>,
    ) {
        /** Uses the active data root and both default profile locations in production. */
        @Autowired
        constructor(
            @Qualifier("serverDataRoot") serverDataRoot: Path,
        ) : this(serverDataRoot, ServerDataPathResolver.protectedDefaultProfileRoots())

        /** Compatibility constructor for direct tests and legacy callers. */
        constructor(databasePath: String) : this(WorkspaceFilePaths.serverDataRootFromDatabasePath(databasePath))

        /** Fails when [directory] overlaps protected application data. */
        fun requireGrantable(directory: Path) {
            val root = directory.toRealPath()
            require(protectedRoots().none { protected -> root.startsWith(protected) || protected.startsWith(root) }) {
                "ACCESS_DENIED: $APP_NAME configuration and data directories cannot be granted"
            }
        }

        /** Resolves installed runtime paths without including an ancestor or descendant of a protected directory. */
        internal fun terminalRuntimeSources(targets: List<Path>): Map<Path, Path> {
            val roots = protectedRoots() + setOf(serverDataRoot.toRealPath())
            return buildMap {
                for (target in targets) {
                    val source =
                        try {
                            target.toRealPath()
                        } catch (_: NoSuchFileException) {
                            continue
                        }
                    if (targets.any(source::startsWith) && roots.none { root -> source.startsWith(root) || root.startsWith(source) }) {
                        put(target, source)
                    }
                }
            }
        }

        private fun protectedRoots(): Set<Path> =
            (defaultProfileRoots + setOf(serverDataRoot, Path.of("application", "src", "main", "resources", "config")))
                .mapNotNull { it.toAbsolutePath().normalize().existingCanonicalDirectory() }
                .toSet()

        private fun Path.existingCanonicalDirectory(): Path? = takeIf { Files.isDirectory(it) }?.toRealPath()
    }
