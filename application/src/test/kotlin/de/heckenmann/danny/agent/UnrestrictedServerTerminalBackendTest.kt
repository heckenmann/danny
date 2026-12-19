/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

import de.heckenmann.danny.agent.tools.TerminalHost
import de.heckenmann.danny.agent.tools.TerminalSandboxRequest
import de.heckenmann.danny.knowledge.PreferenceStore
import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.workspace.ServerTerminalDirectory
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class UnrestrictedServerTerminalBackendTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `native shell preserves output and exit status`() {
        val backend = UnrestrictedServerTerminalBackend()
        assumeTrue(backend.supportsPlatform())
        val windows = System.getProperty("os.name").startsWith("Windows")
        val command = if (windows) "echo terminal-ok & exit /b 7" else "printf 'terminal-ok\\n'; exit 7"
        val execution = backend.start(request(command), directory())
        try {
            assertTrue(
                execution.output
                    .bufferedReader()
                    .use { it.readText() }
                    .contains("terminal-ok"),
            )
            assertEquals(7, execution.awaitExit())
        } finally {
            execution.cancel()
        }
    }

    @Test
    fun `revocation stops a background descendant after its original shell exits`() {
        val backend = UnrestrictedServerTerminalBackend()
        assumeTrue(backend.supportsPlatform() && !System.getProperty("os.name").startsWith("Windows"))
        val preferences = mockk<PreferenceStore>()
        var mode = "unrestricted"
        every { preferences.getPreference(any()) } answers { mode }
        every { preferences.setPreference(any(), any()) } answers { mode = secondArg() }
        val consent = ServerTerminalConsent(preferences)
        val command = "sleep 60 & printf '%s %s\\n' \$\$ \$!"
        val execution = assertNotNull(consent.launch(null) { backend.start(request(command), directory()) })
        try {
            val (shell, child) =
                execution.output
                    .bufferedReader()
                    .readLine()
                    .split(" ")
                    .map(String::toLong)
            ProcessHandle.of(shell).ifPresent { it.onExit().get(5, java.util.concurrent.TimeUnit.SECONDS) }
            val handle = ProcessHandle.of(child).orElseThrow()
            assertTrue(handle.isAlive)
            consent.setEnabled(false)
            assertFalse(consent.isEnabled())
            val state = ProcessBuilder("/bin/ps", "-o", "stat=", "-p", child.toString()).start()
            val status = state.inputStream.bufferedReader().use { it.readText().trim() }
            state.waitFor()
            assertTrue(status.isEmpty() || status.startsWith("Z"), "Child is still running: $status")
        } finally {
            execution.cancel()
        }
    }

    private fun directory() = ServerTerminalDirectory(root, root, DirectoryAccessMode.READ_WRITE, captureIdentity = false)

    private fun request(command: String) = TerminalSandboxRequest(TerminalHost.SERVER, command, null, null)
}
