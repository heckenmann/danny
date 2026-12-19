/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.protocol.ApplicationInformation
import de.heckenmann.danny.protocol.ApplicationInformationPort
import org.springframework.stereotype.Component

/** Supplies non-sensitive metadata from the local packaged runtime. */
@Component
internal class RunningApplicationInformationPort(
    private val versionSource: de.heckenmann.danny.update.ApplicationVersionSource,
) : ApplicationInformationPort {
    override fun current(): ApplicationInformation =
        ApplicationInformation(
            version = versionSource.currentVersion(),
            runtimeName = System.getProperty("java.vm.name", "Java runtime"),
            runtimeVersion = Runtime.version().toString(),
            operatingSystem = System.getProperty("os.name", "Unknown OS"),
            operatingSystemVersion = System.getProperty("os.version", "Unknown version"),
            architecture = System.getProperty("os.arch", "Unknown architecture"),
        )
}
