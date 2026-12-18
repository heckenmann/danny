/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.application

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import de.heckenmann.danny.protocol.ConversationPort

/** Remembers the client-aware conversation boundary for the supplied desktop dependencies. */
@Composable
internal fun rememberClientRuntimeConversationPort(deps: ComposeApplicationDependencies): ConversationPort =
    remember(deps.applicationPort.conversation, deps.clientRuntimeDiagnostics, deps.clientProcessInventoryDiagnostics) {
        ClientRuntimeConversationPort(
            deps.applicationPort.conversation,
            deps.clientRuntimeDiagnostics,
            deps.clientProcessInventoryDiagnostics,
        )
    }
