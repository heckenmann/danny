/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.application

import de.heckenmann.danny.protocol.ProjectMetadata
import kotlin.test.Test
import kotlin.test.assertEquals

class ComposeStartupStateTest {
    @Test
    fun `initial status tells the user that the ui is starting`() {
        val status = StartupStatus.initial()

        assertEquals(StartupPhase.STARTING_UI, status.phase)
        assertEquals("Starting the user interface", status.message())
    }

    @Test
    fun `server and runtime phases expose safe messages`() {
        assertEquals("Starting the local runtime", StartupStatus.startingServer().message())
        assertEquals("Loading ${ProjectMetadata.DISPLAY_NAME}", StartupStatus.loadingRuntime().message())
        assertEquals("Connecting to ${ProjectMetadata.DISPLAY_NAME}", StartupStatus.handshaking().message())
        assertEquals("Ready", StartupStatus.ready().message())
    }

    @Test
    fun `failure without details uses a generic message`() {
        val status = StartupStatus.failed()

        assertEquals(StartupPhase.FAILED, status.phase)
        assertEquals("${ProjectMetadata.DISPLAY_NAME} could not be started", status.message())
    }

    @Test
    fun `failure can show a sanitized detail`() {
        val status = StartupStatus(StartupPhase.FAILED, "Remote server is unavailable")

        assertEquals("Remote server is unavailable", status.message())
    }
}
