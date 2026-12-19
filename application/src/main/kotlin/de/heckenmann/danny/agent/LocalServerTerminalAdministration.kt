/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.protocol.DirectoryGrantOrigin
import de.heckenmann.danny.protocol.TerminalConsentPort
import de.heckenmann.danny.protocol.TerminalConsentSnapshot
import de.heckenmann.danny.workspace.DirectoryGrantService
import org.springframework.stereotype.Component

/** Administration reached directly by the embedded desktop, outside model-facing tool settings. */
@Component
internal class LocalServerTerminalAdministration(
    private val consent: ServerTerminalConsent,
    private val grants: DirectoryGrantService,
    private val backend: LinuxServerTerminalBackend,
    private val unrestrictedBackend: UnrestrictedServerTerminalBackend = UnrestrictedServerTerminalBackend(),
) : TerminalConsentPort {
    override fun snapshot(): TerminalConsentSnapshot {
        val ready = backend.supportsPlatform()
        return TerminalConsentSnapshot(
            enabled = consent.isEnabled(),
            canEnable = ready,
            unrestricted = consent.isUnrestricted(),
            canEnableUnrestricted = unrestrictedBackend.supportsPlatform(),
            executionNotice =
                "Commands on the application server run with the server process's operating-system account permissions, " +
                    "further restricted by the terminal sandbox. System command files are mounted read-only." +
                    if (ready) "" else " A working Bubblewrap sandbox on Linux x86-64 is required.",
            directories =
                listOf("Managed server workspace (read and write)") +
                    grants.listGrants().filter { it.origin == DirectoryGrantOrigin.SERVER && grants.isAvailable(it) }.map { grant ->
                        val access = if (grant.mode == DirectoryAccessMode.READ_WRITE) "read and write" else "read only"
                        "${grant.displayName} ($access)"
                    },
        )
    }

    override fun setUnrestricted(): TerminalConsentSnapshot {
        check(unrestrictedBackend.supportsPlatform()) { "The server shell is unavailable." }
        consent.setUnrestricted()
        return snapshot()
    }

    override fun setEnabled(enabled: Boolean): TerminalConsentSnapshot {
        check(!enabled || backend.supportsPlatform()) { "The server terminal sandbox is unavailable." }
        consent.setEnabled(enabled)
        return snapshot()
    }
}
