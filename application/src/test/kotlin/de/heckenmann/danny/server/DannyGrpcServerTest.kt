/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.protocol.ConversationPort
import io.mockk.mockk
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Verifies lifecycle ownership of the embedded in-process server. */
class DannyGrpcServerTest {
    private val server =
        DannyGrpcServer(
            DannyGrpcSessionService(mockk<ConversationPort>(relaxed = true)),
            "test-danny",
        )

    @AfterTest
    fun closeServer() {
        server.close()
    }

    @Test
    fun `in process endpoint becomes ready and closes cleanly`() {
        assertFalse(server.isReady())

        server.start()
        server.start()

        assertTrue(server.isReady())
        assertFalse(server.inProcessServerName().isBlank())
        server.close()
        assertFalse(server.isReady())
    }
}
