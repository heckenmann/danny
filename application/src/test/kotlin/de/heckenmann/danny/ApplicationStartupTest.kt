/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny

import de.heckenmann.danny.server.DannyGrpcServer
import org.junit.jupiter.api.Test
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ApplicationStartupTest {
    @Test
    fun `application context starts and closes`() {
        val context =
            SpringApplicationBuilder(DannyApplication::class.java)
                .web(WebApplicationType.NONE)
                .properties(
                    "danny.ui.enabled=false",
                    "danny.db.path=jdbc:h2:mem:application-startup",
                    "spring.main.lazy-initialization=true",
                ).run()
        try {
            assertTrue(context.isActive)
            assertEquals("off", context.environment.getProperty("spring.main.banner-mode"))
        } finally {
            context.close()
        }
        assertTrue(!context.isActive)
    }

    @Test
    fun `obsolete server network options do not open a TCP listener`() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { occupied ->
            SpringApplicationBuilder(DannyApplication::class.java)
                .web(WebApplicationType.NONE)
                .properties(
                    "danny.db.path=jdbc:h2:mem:obsolete-network-option",
                    "spring.main.lazy-initialization=true",
                ).run(
                    "--danny.server.port=${occupied.localPort}",
                    "--danny.server.bind-address=${occupied.inetAddress.hostAddress}",
                    "--danny.server.in-process-name=obsolete-network-option",
                ).use { context ->
                    assertTrue(context.getBean(DannyGrpcServer::class.java).isReady())
                }
        }
    }
}
