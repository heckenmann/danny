/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

import de.heckenmann.danny.agent.tools.TerminalSandboxExecution
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** A Windows job tracks inherited processes even after their command shell exits. */
internal class WindowsTerminalExecution private constructor(
    private val process: Process,
    private val job: MemorySegment,
) : TerminalSandboxExecution {
    private val lock = Any()
    private var closed = false

    override val output get() = process.inputStream

    override fun awaitExit(): Int {
        val status = process.waitFor()
        while (true) {
            synchronized(lock) {
                if (closed) return status
                if (activeProcesses(job) == 0) {
                    close()
                    return status
                }
            }
            Thread.sleep(25)
        }
    }

    override fun cancel() {
        synchronized(lock) {
            if (closed) return
            check(terminateJob.invokeWithArguments(job, 1) as Int != 0) { "Could not terminate the terminal job." }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (activeProcesses(job) != 0) {
                check(System.nanoTime() < deadline) { "Terminal job did not stop after cancellation." }
                Thread.sleep(25)
            }
            check(process.waitFor(5, TimeUnit.SECONDS)) { "Terminal shell did not stop after cancellation." }
            close()
        }
    }

    private fun close() {
        check(closeHandle.invokeWithArguments(job) as Int != 0) { "Could not close the terminal job." }
        closed = true
    }

    companion object {
        fun start(
            shell: List<String>,
            command: String,
            directory: Path,
        ): WindowsTerminalExecution {
            val job = createJob.invokeWithArguments(MemorySegment.NULL, MemorySegment.NULL) as MemorySegment
            check(job != MemorySegment.NULL) { "Could not create the terminal job." }
            var process: Process? = null
            try {
                // The shell blocks on stdin until the job has been assigned.
                val started =
                    ProcessBuilder(shell + "set /p DANNY_TERMINAL_START= && $command")
                        .directory(directory.toFile())
                        .redirectErrorStream(true)
                        .start()
                process = started
                val handle =
                    openProcess.invokeWithArguments(
                        PROCESS_SET_QUOTA or PROCESS_TERMINATE,
                        0,
                        started.pid().toInt(),
                    ) as MemorySegment
                check(handle != MemorySegment.NULL) { "Could not open the terminal process." }
                try {
                    check(assignJob.invokeWithArguments(job, handle) as Int != 0) { "Could not assign the terminal process to its job." }
                } finally {
                    closeHandle.invokeWithArguments(handle) as Int
                }
                started.outputStream.use { it.write("start\r\n".toByteArray()) }
                return WindowsTerminalExecution(started, job)
            } catch (failure: Exception) {
                terminateJob.invokeWithArguments(job, 1) as Int
                process?.destroyForcibly()
                closeHandle.invokeWithArguments(job) as Int
                throw failure
            }
        }

        private fun activeProcesses(job: MemorySegment): Int =
            Arena.ofConfined().use { arena ->
                val accounting = arena.allocate(BASIC_ACCOUNTING_SIZE.toLong(), 8)
                check(
                    queryJob.invokeWithArguments(
                        job,
                        BASIC_ACCOUNTING_INFORMATION,
                        accounting,
                        BASIC_ACCOUNTING_SIZE,
                        MemorySegment.NULL,
                    ) as Int !=
                        0,
                ) {
                    "Could not inspect terminal job accounting."
                }
                accounting.get(ValueLayout.JAVA_INT, ACTIVE_PROCESSES_OFFSET)
            }

        // JOBOBJECT_BASIC_ACCOUNTING_INFORMATION contains four 64-bit counters and four DWORDs.
        private const val BASIC_ACCOUNTING_INFORMATION = 1
        private const val BASIC_ACCOUNTING_SIZE = 48
        private const val ACTIVE_PROCESSES_OFFSET = 40L
        private const val PROCESS_SET_QUOTA = 0x0100
        private const val PROCESS_TERMINATE = 0x0001
        private val kernel = SymbolLookup.libraryLookup("kernel32", Arena.global())
        private val linker = Linker.nativeLinker()
        private val address = ValueLayout.ADDRESS
        private val integer = ValueLayout.JAVA_INT
        private val createJob =
            linker.downcallHandle(
                kernel.find("CreateJobObjectW").orElseThrow(),
                FunctionDescriptor.of(address, address, address),
            )
        private val openProcess =
            linker.downcallHandle(
                kernel.find("OpenProcess").orElseThrow(),
                FunctionDescriptor.of(address, integer, integer, integer),
            )
        private val assignJob =
            linker.downcallHandle(
                kernel.find("AssignProcessToJobObject").orElseThrow(),
                FunctionDescriptor.of(integer, address, address),
            )
        private val terminateJob =
            linker.downcallHandle(
                kernel.find("TerminateJobObject").orElseThrow(),
                FunctionDescriptor.of(integer, address, integer),
            )
        private val closeHandle = linker.downcallHandle(kernel.find("CloseHandle").orElseThrow(), FunctionDescriptor.of(integer, address))
        private val queryJob =
            linker.downcallHandle(
                kernel.find("QueryInformationJobObject").orElseThrow(),
                FunctionDescriptor.of(integer, address, integer, address, integer, address),
            )
    }
}
