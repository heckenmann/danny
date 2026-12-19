/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.ServerConnectorDiagnostic
import de.heckenmann.danny.agent.tools.api.ServerConnectorDiagnosticsPort
import org.springframework.stereotype.Component

/** Reports unavailable until the modular connector registry from issue #52 is implemented. */
@Component
class ServerConnectorDiagnosticsPortAdapter : ServerConnectorDiagnosticsPort {
    override fun snapshot() =
        ServerConnectorDiagnostic(available = false, configuredCount = null, reason = "connector_framework_not_configured")
}
