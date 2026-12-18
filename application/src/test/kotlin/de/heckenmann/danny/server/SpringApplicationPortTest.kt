/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.agent.AgentManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test

/** Verifies delegation from the application composition port to the agent manager. */
class SpringApplicationPortTest {
    @Test
    fun `cancel active work delegates to agent manager`() {
        val manager = mockk<AgentManager>(relaxed = true)
        val lifecycle = mockk<de.heckenmann.danny.protocol.LifecyclePort>()
        every { lifecycle.closing } returns false
        val port =
            SpringApplicationPort(
                conversation = mockk(),
                conversationSuggestions = mockk(),
                todos = mockk(),
                agents = mockk(),
                providers = mockk(),
                settings = mockk(),
                openSourceLicenses = mockk(),
                applicationInformation = mockk(),
                updates = mockk(),
                onboarding = mockk(),
                mainAgentMemory = mockk(),
                skills = mockk(),
                workspaceFiles = mockk(),
                directoryAccess = mockk(),
                canvas = mockk(),
                layout = mockk(),
                activity = mockk(),
                lifecycle = lifecycle,
                agentManager = manager,
            )

        port.cancelActiveWork()

        verify(exactly = 1) { manager.cancelAllRunningActions() }
        verify(exactly = 1) { manager.cancelAllActiveTodos() }
    }

    @Test
    fun `cancel active work cancels the manager scope during shutdown`() {
        val manager = mockk<AgentManager>(relaxed = true)
        val lifecycle = mockk<de.heckenmann.danny.protocol.LifecyclePort>()
        every { lifecycle.closing } returns true
        val port =
            SpringApplicationPort(
                conversation = mockk(),
                conversationSuggestions = mockk(),
                todos = mockk(),
                agents = mockk(),
                providers = mockk(),
                settings = mockk(),
                openSourceLicenses = mockk(),
                applicationInformation = mockk(),
                updates = mockk(),
                onboarding = mockk(),
                mainAgentMemory = mockk(),
                skills = mockk(),
                workspaceFiles = mockk(),
                directoryAccess = mockk(),
                canvas = mockk(),
                layout = mockk(),
                activity = mockk(),
                lifecycle = lifecycle,
                agentManager = manager,
            )

        port.cancelActiveWork()

        verify(exactly = 1) { manager.cancelActiveWork() }
        verify(exactly = 0) { manager.cancelAllRunningActions() }
        verify(exactly = 0) { manager.cancelAllActiveTodos() }
    }
}
