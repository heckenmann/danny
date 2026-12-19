/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.application

import de.heckenmann.danny.protocol.CancellationToken
import de.heckenmann.danny.protocol.ClientProcessInventoryDiagnosticsPort
import de.heckenmann.danny.protocol.ClientProcessInventoryRequest
import de.heckenmann.danny.protocol.ClientRuntimeDiagnosticsPort
import de.heckenmann.danny.protocol.ConversationPort
import de.heckenmann.danny.protocol.ConversationStreamRequest
import de.heckenmann.danny.protocol.ConversationStreamResult
import de.heckenmann.danny.protocol.ConversationStreamUpdate

/** Exposes request-scoped client data sources without collecting data during ordinary chats. */
internal class ClientRuntimeConversationPort(
    private val delegate: ConversationPort,
    private val diagnostics: ClientRuntimeDiagnosticsPort,
    private val processDiagnostics: ClientProcessInventoryDiagnosticsPort = ClientProcessInventoryDiagnosticsPort { null },
) : ConversationPort by delegate {
    override suspend fun stream(
        request: ConversationStreamRequest,
        token: CancellationToken,
        onChunk: (ConversationStreamUpdate) -> Unit,
    ): ConversationStreamResult {
        val requester =
            /** Provides client data only when a server-side tool explicitly requests it. */
            object : de.heckenmann.danny.protocol.ClientDataRequestPort {
                /** Requests the client runtime only when a server-side tool needs it. */
                override fun requestRuntimeSnapshot() = runCatching { diagnostics.snapshot() }.getOrNull()

                /** Requests client processes only when a server-side tool needs them. */
                override fun requestProcessInventory(request: ClientProcessInventoryRequest) =
                    runCatching { processDiagnostics.snapshot(request) }.getOrNull()
            }
        return delegate.stream(request.copy(clientDataRequester = requester), token, onChunk)
    }
}
