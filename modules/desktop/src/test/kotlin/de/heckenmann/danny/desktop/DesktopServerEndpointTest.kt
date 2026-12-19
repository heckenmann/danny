/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Verifies that endpoint choices remain explicit and do not silently fall back. */
class DesktopServerEndpointTest {
    @Test
    fun `local endpoint preserves the configured in process name`() {
        assertEquals("danny-local", DesktopServerEndpoint.LocalInProcess("danny-local").name)
    }

    @Test
    fun `remote endpoint preserves host and port`() {
        val endpoint = DesktopServerEndpoint.RemoteTls("server.example", 7443)
        assertEquals("server.example", endpoint.host)
        assertEquals(7443, endpoint.port)
    }

    @Test
    fun `missing remote endpoint selects local transport`() {
        assertEquals(
            DesktopServerEndpoint.LocalInProcess("danny-local"),
            DesktopServerEndpointSelector.select(emptyMap()),
        )
    }

    @Test
    fun `desktop bootstrap resolves the default endpoint`() {
        assertEquals(DesktopServerEndpoint.LocalInProcess("danny-local"), selectEndpoint())
    }

    @Test
    fun `explicit grpcs endpoint selects remote transport`() {
        assertEquals(
            DesktopServerEndpoint.RemoteTls("server.example", 7443),
            DesktopServerEndpointSelector.select(
                mapOf(DesktopServerEndpointSelector.REMOTE_ENDPOINT_PROPERTY to "grpcs://server.example:7443"),
            ),
        )
    }

    @Test
    fun `invalid endpoint scheme is rejected`() {
        val exception =
            runCatching {
                DesktopServerEndpointSelector.select(
                    mapOf(DesktopServerEndpointSelector.REMOTE_ENDPOINT_PROPERTY to "http://server.example:7443"),
                )
            }.exceptionOrNull()
        assertTrue(exception is IllegalArgumentException)
    }

    @Test
    fun `remote endpoint parser rejects credentials paths queries and fragments`() {
        listOf(
            "grpcs://user@server.example:7443",
            "grpcs://server.example:7443/path",
            "grpcs://server.example:7443?debug=true",
            "grpcs://server.example:7443#fragment",
        ).forEach { endpoint ->
            val exception = runCatching { DesktopServerEndpointSelector.parseRemoteEndpoint(endpoint) }.exceptionOrNull()
            assertTrue(exception is IllegalArgumentException)
        }
    }
}
