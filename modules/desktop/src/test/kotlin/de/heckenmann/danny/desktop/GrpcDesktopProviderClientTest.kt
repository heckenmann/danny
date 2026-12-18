/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import de.heckenmann.danny.protocol.ProviderAdapter
import de.heckenmann.danny.protocol.ProviderConfiguration
import de.heckenmann.danny.protocol.ProviderModel
import de.heckenmann.danny.protocol.ProviderPort
import de.heckenmann.danny.protocol.ProviderProfile
import de.heckenmann.danny.protocol.ProviderSignInSession
import de.heckenmann.danny.server.DannyGrpcServer
import de.heckenmann.danny.server.DannyGrpcSessionService
import de.heckenmann.danny.server.GrpcDesktopProviderService
import io.grpc.StatusRuntimeException
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Verifies provider catalog and sign-in calls through the same-process transport using fixtures only. */
class GrpcDesktopProviderClientTest {
    @Test
    fun `provider reads updates sign-in and notifications do not use the direct bridge`() =
        runBlocking {
            val providers = mockk<ProviderPort>(relaxed = true)
            val model = ProviderModel("model")
            val profile = ProviderProfile("test", "Fixture", ProviderAdapter.OLLAMA, "http://localhost", models = listOf(model))
            val old = profile.copy(name = "Old fixture")
            val saved = profile.copy(id = "server-assigned")
            val committed = ProviderConfiguration(listOf(saved), saved.id, model.id)
            val signIn = ProviderSignInSession("fixture", "https://example.invalid/fixture")
            val publish = CompletableFuture<() -> Unit>()
            val closed = CompletableFuture<Unit>()
            val received = CompletableFuture<Unit>()
            every { providers.listProviders() } returns listOf(profile)
            every { providers.replaceProfiles(listOf(profile), listOf(old)) } returns committed
            every { providers.getProvider("missing") } returns null
            every { providers.addChangeListener(any()) } answers {
                publish.complete(firstArg())
                AutoCloseable { closed.complete(Unit) }
            }
            coEvery { providers.discoverModels(profile) } returns listOf(model)
            coEvery { providers.beginStagedDirectSignIn(profile) } returns signIn

            DannyGrpcServer(
                sessionService = DannyGrpcSessionService(mockk()),
                inProcessName = UUID.randomUUID().toString(),
                desktopServices =
                    listOf(
                        GrpcDesktopProviderService(providers),
                    ),
            ).use { server ->
                server.start()
                val ui =
                    LocalApplicationConnection(server.inProcessServerName()).use {
                        it.awaitReady()
                        val port = it.application.providers
                        assertEquals(listOf(profile), port.listProviders())
                        assertNull(port.getProvider("missing"))
                        assertEquals(listOf(model), port.discoverModels(profile))
                        assertEquals(signIn, port.beginStagedDirectSignIn(profile))
                        assertEquals(committed, port.replaceProfiles(listOf(profile), listOf(old)))
                        port.addChangeListener { received.complete(Unit) }.use {
                            publish.get(3, TimeUnit.SECONDS)()
                            received.get(3, TimeUnit.SECONDS)
                        }
                        closed.get(3, TimeUnit.SECONDS)
                        port
                    }
                assertFailsWith<StatusRuntimeException> { ui.listProviders() }
                verify(exactly = 1) { providers.replaceProfiles(listOf(profile), listOf(old)) }
            }
        }
}
