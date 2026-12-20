/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import de.heckenmann.danny.protocol.ProjectMetadata
import net.harawata.appdirs.AppDirsFactory
import java.nio.file.Path

/** Resolves client-owned bootstrap configuration before a Danny server is connected. */
internal object ClientConfigPathResolver {
    private const val BOOKMARK_FILE = "startup-servers.json"
    private const val CLIENT_CONFIG_ROOT_PROPERTY = "danny.client.config-root"

    private fun configuredConfigRoot(): String? = System.getProperty(CLIENT_CONFIG_ROOT_PROPERTY)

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
}
