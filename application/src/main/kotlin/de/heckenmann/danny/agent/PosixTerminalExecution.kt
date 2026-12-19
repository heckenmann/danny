/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

import de.heckenmann.danny.agent.tools.TerminalSandboxExecution
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** Owns a job-control group independently of the lifetime of the command shell. */
internal class PosixTerminalExecution private constructor(
    private val process: Process,
    private val group: Long,
) : TerminalSandboxExecution {
    private val lock = Any()
    private var stopped = false

    override val output get() = process.inputStream

    override fun awaitExit(): Int {
        val status = process.waitFor()
        while (true) {
            synchronized(lock) {
                if (stopped || !groupAlive()) {
                    stopped = true
                    return status
                }
            }
            Thread.sleep(25)
        }
    }

    override fun cancel() {
        synchronized(lock) {
            if (stopped) return
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (groupAlive()) {
                val signal =
                    ProcessBuilder("/bin/bash", "-c", "kill -KILL -- -\$1 2>/dev/null", "danny-terminal", group.toString())
                        .redirectErrorStream(true)
                        .start()
                check(signal.waitFor(1, TimeUnit.SECONDS)) { "Could not signal the terminal process group." }
                check(System.nanoTime() < deadline) { "Terminal process group did not stop after cancellation." }
                Thread.sleep(25)
            }
            process.destroyForcibly()
            check(process.waitFor(5, TimeUnit.SECONDS)) { "Terminal supervisor did not stop after cancellation." }
            stopped = true
        }
    }

    private fun groupAlive(): Boolean {
        val inventory = ProcessBuilder("/bin/ps", "-axo", "pgid=,stat=").redirectErrorStream(true).start()
        val rows = inventory.inputStream.bufferedReader().use { it.readLines() }
        check(inventory.waitFor(1, TimeUnit.SECONDS) && inventory.exitValue() == 0) { "Could not inspect terminal process group." }
        return rows.any { row ->
            val columns = row.trim().split(Regex("\\s+"), limit = 2)
            columns.firstOrNull()?.toLongOrNull() == group && columns.getOrElse(1) { "" }.firstOrNull() != 'Z'
        }
    }

    companion object {
        fun start(
            shell: List<String>,
            command: String,
            directory: Path,
        ): PosixTerminalExecution {
            val process =
                ProcessBuilder(shell + listOf(SUPERVISOR, "danny-terminal", command))
                    .directory(directory.toFile())
                    .redirectErrorStream(true)
                    .start()
            var execution: PosixTerminalExecution? = null
            try {
                // The command waits for the handshake before it can create any descendants.
                val group =
                    buildString {
                        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                        while (length < 32) {
                            if (process.inputStream.available() > 0) {
                                val byte = process.inputStream.read()
                                if (byte == '\n'.code) break
                                check(byte in '0'.code..'9'.code) { "Invalid terminal supervisor response." }
                                append(byte.toChar())
                            } else {
                                check(process.isAlive && System.nanoTime() < deadline) { "Terminal supervisor did not start." }
                                Thread.sleep(10)
                            }
                        }
                    }.toLong()
                check(group > 1) { "Invalid terminal process group." }
                execution = PosixTerminalExecution(process, group)
                process.outputStream.use { input -> input.write("start\n".toByteArray()) }
                return execution
            } catch (failure: Exception) {
                runCatching {
                    if (execution != null) {
                        execution.cancel()
                    } else {
                        process.outputStream.close()
                        process.destroyForcibly()
                    }
                }.exceptionOrNull()?.let(failure::addSuppressed)
                throw failure
            }
        }

        // Job control assigns the background command its own process group. Keep the supervisor
        // alive until ordinary inherited children have exited, including after the command shell exits.
        private val SUPERVISOR =
            """
            set -m
            (read -r start && exec /bin/bash -c "$1") <&0 &
            child=${'$'}!
            printf '%s\n' "${'$'}child"
            wait "${'$'}child"
            status=${'$'}?
            while :; do
                processes=${'$'}(/bin/ps -axo pgid=,stat=) || exit 1
                /usr/bin/awk -v group="${'$'}child" \
                    '$1 == group && $2 !~ /^Z/ { live = 1 } END { exit !live }' <<< "${'$'}processes" || break
                /bin/sleep 0.1
            done
            exit "${'$'}status"
            """.trimIndent()
    }
}
