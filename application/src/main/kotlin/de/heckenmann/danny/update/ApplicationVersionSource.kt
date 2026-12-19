/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.update

import de.heckenmann.danny.branding.APP_NAME
import org.springframework.stereotype.Component

/** Supplies the version embedded in the running Danny distribution. */
internal fun interface ApplicationVersionSource {
    /** Return the normalized application version without a leading `v`. */
    fun currentVersion(): String
}

/** Reads the build-generated version resource packaged with the application. */
@Component
internal class PackagedApplicationVersionSource : ApplicationVersionSource {
    override fun currentVersion(): String =
        javaClass.classLoader
            .getResourceAsStream(VERSION_RESOURCE)
            ?.bufferedReader()
            ?.use { it.readText().trim() }
            ?.takeIf(String::isNotBlank)
            ?: error("The packaged $APP_NAME version is unavailable")

    private companion object {
        const val VERSION_RESOURCE = "danny-version.txt"
    }
}
