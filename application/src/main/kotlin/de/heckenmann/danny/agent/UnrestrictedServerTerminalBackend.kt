/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

import de.heckenmann.danny.agent.tools.TerminalSandboxExecution
import de.heckenmann.danny.agent.tools.TerminalSandboxRequest
import de.heckenmann.danny.workspace.ServerTerminalDirectory
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path

/** Executes commands directly with the server process account after explicit user consent. */
@Component
internal class UnrestrictedServerTerminalBackend {
    fun start(
        request: TerminalSandboxRequest,
        directory: ServerTerminalDirectory,
    ): TerminalSandboxExecution {
        val shell = checkNotNull(shellCommand()) { "The server shell is unavailable." }
        return if (isWindows()) {
            WindowsTerminalExecution.start(shell, request.command, directory.workingDirectory)
        } else {
            PosixTerminalExecution.start(shell, request.command, directory.workingDirectory)
        }
    }

    fun supportsPlatform(): Boolean = shellCommand() != null

    private fun shellCommand(): List<String>? =
        when {
            isWindows() ->
                System
                    .getenv("SystemRoot")
                    ?.let { Path.of(it, "System32", "cmd.exe") }
                    ?.takeIf(Files::isExecutable)
                    ?.let { listOf(it.toString(), "/d", "/s", "/c") }
            Files.isExecutable(Path.of("/bin/bash")) &&
                Files.isExecutable(Path.of("/bin/ps")) &&
                Files.isExecutable(Path.of("/usr/bin/awk")) -> listOf("/bin/bash", "-c")
            else -> null
        }

    private fun isWindows(): Boolean = System.getProperty("os.name").startsWith("Windows")
}
