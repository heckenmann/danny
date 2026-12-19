/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

import de.heckenmann.danny.agent.tools.TerminalHost
import de.heckenmann.danny.agent.tools.TerminalSandboxExecution
import de.heckenmann.danny.agent.tools.TerminalSandboxLauncher
import de.heckenmann.danny.agent.tools.TerminalSandboxRequest
import de.heckenmann.danny.workspace.ServerTerminalDirectories
import de.heckenmann.danny.workspace.ServerTerminalDirectory
import org.springframework.stereotype.Component

/** Executes authorized terminal requests on the application server. */
internal fun interface ServerTerminalBackend {
    /** Starts the sandbox with the authorized directory and any narrower task scope. */
    fun start(
        request: TerminalSandboxRequest,
        directory: ServerTerminalDirectory,
        context: Map<String, Any>,
    ): TerminalSandboxExecution?
}

/** Routes server terminal invocations through the server's consent gate. */
@Component
internal class TerminalExecutionRouter(
    private val serverConsent: ServerTerminalConsent,
    private val directories: ServerTerminalDirectories,
    private val serverBackend: ServerTerminalBackend? = null,
    private val unrestrictedBackend: UnrestrictedServerTerminalBackend? = null,
) : TerminalSandboxLauncher {
    override fun launch(
        request: TerminalSandboxRequest,
        context: Map<String, Any>,
    ): TerminalSandboxExecution? =
        when (request.target) {
            TerminalHost.SERVER ->
                serverConsent.launch(
                    request.grantId,
                ) {
                    val unrestricted = serverConsent.isUnrestricted()
                    val directory = directories.resolve(request, captureIdentity = !unrestricted)
                    if (unrestricted) {
                        unrestrictedBackend?.start(request, directory)
                    } else {
                        serverBackend?.start(request, directory, context)
                    }
                }
            TerminalHost.CLIENT -> null
        }
}
