/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.agent.provider.ProviderCatalogConflictException
import de.heckenmann.danny.error.CanvasOperationException
import de.heckenmann.danny.protocol.ProtocolErrorCategory
import de.heckenmann.danny.protocol.ProtocolOperationException
import de.heckenmann.danny.protocol.fromDesktopRpcFailure
import de.heckenmann.danny.protocol.providerCatalogConflictError
import de.heckenmann.danny.protocol.toDesktopRpcFailure
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame

/** Verifies safe protocol error conversion and cancellation propagation. */
class ProtocolErrorMappingTest {
    @Test
    fun `generic failure becomes a safe structured protocol error`() {
        val failure = IllegalStateException("provider response contains a secret")

        val mapped = assertFailsWith<ProtocolOperationException> { protocolBoundary { throw failure } }

        assertEquals(ProtocolErrorCategory.UNKNOWN, mapped.error.category)
        assertEquals("Request failed", mapped.error.summary)
        assertSame(failure, mapped.cause)
    }

    @Test
    fun `existing protocol error is not wrapped twice`() {
        val original =
            ProtocolOperationException(
                error =
                    de.heckenmann.danny.protocol.UserFacingError(
                        ProtocolErrorCategory.WORKSPACE,
                        "Import failed",
                        "Choose a smaller file.",
                    ),
            )

        val mapped = assertFailsWith<ProtocolOperationException> { protocolBoundary { throw original } }

        assertSame(original, mapped)
    }

    @Test
    fun `canvas validation error keeps its category across grpc mapping`() {
        val failure = CanvasOperationException("Invalid freehand stroke", "Draw from at least two different points.")
        val protocol = assertFailsWith<ProtocolOperationException> { protocolBoundary { throw failure } }

        val remote = protocol.toDesktopRpcFailure()
        val restored = assertIs<ProtocolOperationException>(remote.fromDesktopRpcFailure())

        assertEquals(ProtocolErrorCategory.CANVAS, protocol.error.category)
        assertEquals(protocol.error, restored.error)
        assertSame(failure, protocol.cause)
    }

    @Test
    fun `provider baseline conflict preserves safe recovery information over grpc`() {
        val mapped = ProviderCatalogConflictException().toProtocolOperationException()
        val restored = assertIs<ProtocolOperationException>(mapped.toDesktopRpcFailure().fromDesktopRpcFailure())

        assertEquals(providerCatalogConflictError, restored.error)
    }

    @Test
    fun `cancellation is propagated without conversion`() {
        val cancellation = CancellationException("cancelled")

        val thrown = assertFailsWith<CancellationException> { protocolBoundary { throw cancellation } }

        assertSame(cancellation, thrown)
    }
}
