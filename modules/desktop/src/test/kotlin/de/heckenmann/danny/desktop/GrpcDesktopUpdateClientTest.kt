/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import de.heckenmann.danny.protocol.StagedUpdate
import de.heckenmann.danny.protocol.UpdateAsset
import de.heckenmann.danny.protocol.UpdateDownloadResult
import de.heckenmann.danny.protocol.UpdateInstallResult
import de.heckenmann.danny.protocol.UpdatePort
import de.heckenmann.danny.protocol.UpdateRequest
import de.heckenmann.danny.protocol.UpdateStatus
import de.heckenmann.danny.server.DannyGrpcServer
import de.heckenmann.danny.server.DannyGrpcSessionService
import de.heckenmann.danny.server.GrpcDesktopUpdateService
import io.grpc.StatusRuntimeException
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Verifies that update selection and explicit install requests stay on the local channel. */
class GrpcDesktopUpdateClientTest {
    @Test
    fun `update client preserves selected assets without falling back after disconnect`() =
        runBlocking {
            val updates = mockk<UpdatePort>()
            val request = UpdateRequest(true, "dmg", "v1.2.3-beta", "asset.dmg")
            val asset = UpdateAsset("asset.dmg", 42, null)
            val state =
                UpdateStatus(
                    currentVersion = "1.0",
                    latestVersion = "1.2.3-beta",
                    releaseTag = "v1.2.3-beta",
                    updateAvailable = true,
                    channel = "preview",
                    releaseName = null,
                    releaseNotes = "notes",
                    releaseUrl = null,
                    selectedAsset = asset,
                    availableAssets = listOf(asset),
                )
            val staged = UpdateDownloadResult(StagedUpdate("staged", "1.2.3-beta", asset))
            val install = UpdateInstallResult(true, "started")
            every { updates.check(request) } returns state
            every { updates.download(request) } returns staged
            every { updates.install("staged") } returns install

            DannyGrpcServer(
                sessionService = DannyGrpcSessionService(mockk()),
                inProcessName = UUID.randomUUID().toString(),
                desktopServices =
                    listOf(
                        GrpcDesktopUpdateService(updates),
                    ),
            ).use { server ->
                server.start()
                val ui =
                    LocalApplicationConnection(server.inProcessServerName()).use {
                        it.awaitReady()
                        val port = it.application.updates
                        assertEquals(state, port.check(request))
                        assertEquals(staged, port.download(request))
                        assertEquals(install, port.install("staged"))
                        port
                    }
                assertFailsWith<StatusRuntimeException> { ui.install("staged") }
                verify(exactly = 1) { updates.install("staged") }
            }
        }
}
