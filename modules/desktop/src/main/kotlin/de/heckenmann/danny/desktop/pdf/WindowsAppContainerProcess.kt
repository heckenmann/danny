/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemoryLayout
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.nio.charset.StandardCharsets.UTF_16LE
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/** Starts one Java worker with a private AppContainer token and inherited standard-stream pipes. */
internal class WindowsAppContainerProcess private constructor(
    private val api: WindowsProcessApi,
    private val processHandle: MemorySegment,
    private val inputHandle: MemorySegment,
    private val outputHandle: MemorySegment,
    private val processId: Int,
) : Process() {
    private val exitCode = AtomicInteger(NO_EXIT_CODE)
    private val processLock = ReentrantReadWriteLock()
    private val processHandleClosed = AtomicBoolean()
    private val inputHandleClosed = AtomicBoolean()
    private val outputHandleClosed = AtomicBoolean()
    private val apiClosed = AtomicBoolean()
    private val stdin = WorkerOutputStream()
    private val stdout = WorkerInputStream()

    override fun getOutputStream(): OutputStream = stdin

    override fun getInputStream(): InputStream = stdout

    override fun getErrorStream(): InputStream = InputStream.nullInputStream()

    override fun waitFor(): Int {
        processLock.read {
            if (exitCode.get() != NO_EXIT_CODE) return exitCode.get()
            api.waitFor(processHandle, INFINITE)
        }
        return captureExitCode()
    }

    override fun waitFor(
        timeout: Long,
        unit: TimeUnit,
    ): Boolean {
        processLock.read {
            if (exitCode.get() != NO_EXIT_CODE) return true
            if (!api.waitFor(processHandle, unit.toMillis(timeout).coerceIn(0, MAX_WAIT_MILLIS).toInt())) return false
        }
        captureExitCode()
        return true
    }

    override fun exitValue(): Int {
        if (isAlive) throw IllegalThreadStateException("PDF worker is still running")
        return exitCode.get()
    }

    override fun destroy() {
        processLock.read {
            if (exitCode.get() == NO_EXIT_CODE && api.isRunning(processHandle)) api.terminate(processHandle)
        }
    }

    override fun destroyForcibly(): Process {
        destroy()
        if (isAlive) waitFor()
        return this
    }

    override fun isAlive(): Boolean {
        processLock.read {
            if (exitCode.get() != NO_EXIT_CODE) return false
            if (api.isRunning(processHandle)) return true
        }
        captureExitCode()
        return false
    }

    override fun pid(): Long = processId.toLong()

    private fun captureExitCode(): Int =
        processLock.write {
            if (exitCode.get() == NO_EXIT_CODE) {
                exitCode.set(api.exitCode(processHandle))
                api.closeHandle(processHandle)
                processHandleClosed.set(true)
                closeApiIfFinished()
            }
            exitCode.get()
        }

    private fun closeApiIfFinished() {
        if (processHandleClosed.get() && inputHandleClosed.get() && outputHandleClosed.get() && apiClosed.compareAndSet(false, true)) {
            api.close()
        }
    }

    private inner class WorkerOutputStream : OutputStream() {
        override fun write(value: Int) = write(byteArrayOf(value.toByte()))

        override fun write(
            bytes: ByteArray,
            offset: Int,
            length: Int,
        ) {
            checkRange(bytes.size, offset, length)
            check(!inputHandleClosed.get()) { "PDF worker input is closed" }
            api.writePipe(inputHandle, bytes, offset, length)
        }

        override fun close() {
            if (inputHandleClosed.compareAndSet(false, true)) api.closeHandle(inputHandle)
            closeApiIfFinished()
        }
    }

    private inner class WorkerInputStream : InputStream() {
        override fun read(): Int {
            val single = ByteArray(1)
            return if (read(single, 0, 1) == -1) -1 else single[0].toInt() and 0xff
        }

        override fun read(
            bytes: ByteArray,
            offset: Int,
            length: Int,
        ): Int {
            checkRange(bytes.size, offset, length)
            if (length == 0) return 0
            check(!outputHandleClosed.get()) { "PDF worker output is closed" }
            return api.readPipe(outputHandle, bytes, offset, length)
        }

        override fun close() {
            if (outputHandleClosed.compareAndSet(false, true)) api.closeHandle(outputHandle)
            closeApiIfFinished()
        }
    }

    private fun checkRange(
        size: Int,
        offset: Int,
        length: Int,
    ) {
        if (offset < 0 || length < 0 || length > size - offset) throw IndexOutOfBoundsException()
    }

    companion object {
        private const val NO_EXIT_CODE = Int.MIN_VALUE
        private const val INFINITE = -1
        private const val MAX_WAIT_MILLIS = Int.MAX_VALUE - 1L

        /** Launches Java directly without a shell or additional AppContainer capabilities. */
        fun start(
            java: Path,
            arguments: List<String>,
            workingDirectory: Path,
            appContainerSid: MemorySegment,
            errorFile: Path?,
        ): Process = WindowsProcessApi().start(java, arguments, workingDirectory, appContainerSid, errorFile)
    }

    private class WindowsProcessApi : AutoCloseable {
        private val arena = Arena.ofShared()
        private val linker = Linker.nativeLinker()
        private val kernel32 = SymbolLookup.libraryLookup("kernel32", arena)
        private val pointerSize = ValueLayout.ADDRESS.byteSize().toInt()
        private val sizeLayout = if (pointerSize == Long.SIZE_BYTES) ValueLayout.JAVA_LONG else ValueLayout.JAVA_INT
        private var jobHandle: MemorySegment = MemorySegment.NULL

        fun start(
            java: Path,
            arguments: List<String>,
            workingDirectory: Path,
            appContainerSid: MemorySegment,
            errorFile: Path?,
        ): Process {
            require(java.isAbsolute && workingDirectory.isAbsolute)
            var stdinPipe: Pipe? = null
            var stdoutPipe: Pipe? = null
            var errorHandle = MemorySegment.NULL
            var startupInfo: MemorySegment? = null
            var processHandle: MemorySegment? = null
            var threadHandle: MemorySegment? = null
            try {
                jobHandle = createWorkerJob()
                val securityAttributes = securityAttributes()
                stdinPipe = createPipe(securityAttributes)
                stdoutPipe = createPipe(securityAttributes)
                errorHandle = openErrorStream(securityAttributes, errorFile)
                val inputPipe = checkNotNull(stdinPipe)
                val outputPipe = checkNotNull(stdoutPipe)
                clearInheritance(inputPipe.write)
                clearInheritance(outputPipe.read)
                val attributes = initializeStartupInfo(appContainerSid, inputPipe.read, outputPipe.write, errorHandle)
                startupInfo = attributes
                val processInfo = createSuspendedProcess(java, arguments, workingDirectory, attributes)
                processHandle = processInfo.processHandle
                threadHandle = processInfo.threadHandle
                deleteAttributeList(attributes)
                startupInfo = null
                assignToWorkerJob(checkNotNull(processHandle))
                resumeThread(checkNotNull(threadHandle))
                closeHandle(inputPipe.read)
                closeHandle(outputPipe.write)
                closeHandle(errorHandle)
                errorHandle = MemorySegment.NULL
                closeHandle(checkNotNull(threadHandle))
                threadHandle = null
                return WindowsAppContainerProcess(
                    this,
                    checkNotNull(processHandle),
                    inputPipe.write,
                    outputPipe.read,
                    processInfo.processId,
                )
            } catch (failure: Throwable) {
                startupInfo?.let { quietly { deleteAttributeList(it) } }
                processHandle?.let { handle ->
                    quietly { terminate(handle) }
                    quietly { closeHandle(handle) }
                }
                threadHandle?.let { handle -> quietly { closeHandle(handle) } }
                listOfNotNull(
                    stdinPipe?.read,
                    stdinPipe?.write,
                    stdoutPipe?.read,
                    stdoutPipe?.write,
                    errorHandle.takeUnless { it == MemorySegment.NULL },
                ).forEach {
                    quietly { closeHandle(it) }
                }
                close()
                throw failure
            }
        }

        private fun createSuspendedProcess(
            java: Path,
            arguments: List<String>,
            workingDirectory: Path,
            startupInfo: MemorySegment,
        ): ProcessInfo {
            val processInfo = arena.allocate(pointerSize * 2L + 8L, pointerSize.toLong())
            val (started, error) =
                invokeWithLastError(
                    "CreateProcessW",
                    FunctionDescriptor.of(
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                    ),
                    arena.allocateFrom(java.toString(), UTF_16LE),
                    commandLine(java, arguments),
                    MemorySegment.NULL,
                    MemorySegment.NULL,
                    1,
                    EXTENDED_STARTUP_INFO_PRESENT or CREATE_UNICODE_ENVIRONMENT or CREATE_NO_WINDOW or CREATE_SUSPENDED,
                    environment(workingDirectory),
                    arena.allocateFrom(workingDirectory.toString(), UTF_16LE),
                    startupInfo,
                    processInfo,
                )
            if (started == 0) throw IOException("The isolated PDF worker could not be started (Windows error $error)")
            return ProcessInfo(
                processInfo.get(ValueLayout.ADDRESS, 0),
                processInfo.get(ValueLayout.ADDRESS, pointerSize.toLong()),
                processInfo.get(ValueLayout.JAVA_INT, pointerSize * 2L),
            )
        }

        fun waitFor(
            handle: MemorySegment,
            timeoutMillis: Int,
        ): Boolean {
            val result =
                invoke(
                    "WaitForSingleObject",
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
                    handle,
                    timeoutMillis,
                ) as Int
            if (result == WAIT_OBJECT_0) return true
            if (result == WAIT_TIMEOUT) return false
            throw lastError("The isolated PDF worker could not be monitored")
        }

        fun isRunning(handle: MemorySegment): Boolean = !waitFor(handle, 0)

        fun exitCode(handle: MemorySegment): Int {
            val result = arena.allocate(ValueLayout.JAVA_INT)
            val succeeded =
                invoke(
                    "GetExitCodeProcess",
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
                    handle,
                    result,
                ) as Int
            if (succeeded == 0) throw lastError("The isolated PDF worker exit code is unavailable")
            return result.get(ValueLayout.JAVA_INT, 0)
        }

        fun terminate(handle: MemorySegment) {
            val succeeded =
                invoke(
                    "TerminateProcess",
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
                    handle,
                    2,
                ) as Int
            if (succeeded == 0 && waitFor(handle, 0)) return
            if (succeeded == 0) throw lastError("The isolated PDF worker could not be terminated")
        }

        fun readPipe(
            handle: MemorySegment,
            destination: ByteArray,
            offset: Int,
            length: Int,
        ): Int =
            Arena.ofConfined().use { memory ->
                val buffer = memory.allocate(length.toLong())
                val count = memory.allocate(ValueLayout.JAVA_INT)
                val (succeeded, error) =
                    invokeWithLastError(
                        "ReadFile",
                        FunctionDescriptor.of(
                            ValueLayout.JAVA_INT,
                            ValueLayout.ADDRESS,
                            ValueLayout.ADDRESS,
                            ValueLayout.JAVA_INT,
                            ValueLayout.ADDRESS,
                            ValueLayout.ADDRESS,
                        ),
                        handle,
                        buffer,
                        length,
                        count,
                        MemorySegment.NULL,
                    )
                if (succeeded == 0) {
                    if (error == ERROR_BROKEN_PIPE) return@use -1
                    throw IOException("Reading the isolated PDF worker pipe failed (Windows error $error)")
                }
                val bytesRead = count.get(ValueLayout.JAVA_INT, 0)
                MemorySegment.copy(
                    buffer,
                    ValueLayout.JAVA_BYTE,
                    0,
                    MemorySegment.ofArray(destination),
                    ValueLayout.JAVA_BYTE,
                    offset.toLong(),
                    bytesRead.toLong(),
                )
                bytesRead
            }

        fun writePipe(
            handle: MemorySegment,
            source: ByteArray,
            offset: Int,
            length: Int,
        ) {
            Arena.ofConfined().use { memory ->
                val buffer = memory.allocate(length.toLong())
                MemorySegment.copy(
                    MemorySegment.ofArray(source),
                    ValueLayout.JAVA_BYTE,
                    offset.toLong(),
                    buffer,
                    ValueLayout.JAVA_BYTE,
                    0,
                    length.toLong(),
                )
                val count = memory.allocate(ValueLayout.JAVA_INT)
                val succeeded =
                    invoke(
                        "WriteFile",
                        FunctionDescriptor.of(
                            ValueLayout.JAVA_INT,
                            ValueLayout.ADDRESS,
                            ValueLayout.ADDRESS,
                            ValueLayout.JAVA_INT,
                            ValueLayout.ADDRESS,
                            ValueLayout.ADDRESS,
                        ),
                        handle,
                        buffer,
                        length,
                        count,
                        MemorySegment.NULL,
                    ) as Int
                if (succeeded == 0) throw lastError("Writing the isolated PDF worker pipe failed")
                if (count.get(ValueLayout.JAVA_INT, 0) !=
                    length
                ) {
                    throw IOException("The isolated PDF worker pipe accepted an incomplete frame")
                }
            }
        }

        fun closeHandle(handle: MemorySegment) {
            if (handle !=
                MemorySegment.NULL
            ) {
                invoke("CloseHandle", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS), handle)
            }
        }

        override fun close() {
            if (jobHandle != MemorySegment.NULL) {
                closeHandle(jobHandle)
                jobHandle = MemorySegment.NULL
            }
            arena.close()
        }

        private fun createWorkerJob(): MemorySegment {
            val job =
                invoke(
                    "CreateJobObjectW",
                    FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
                    MemorySegment.NULL,
                    MemorySegment.NULL,
                ) as MemorySegment
            if (job == INVALID_HANDLE_VALUE || job == MemorySegment.NULL) throw lastError("The isolated PDF worker job is unavailable")
            // Kill-on-close requires the extended structure. Its first member holds the basic limits.
            val limitSize = if (pointerSize == Long.SIZE_BYTES) 144L else 112L
            val limits = arena.allocate(limitSize, ValueLayout.JAVA_LONG.byteAlignment())
            limits.set(ValueLayout.JAVA_INT, 16, JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE or JOB_OBJECT_LIMIT_ACTIVE_PROCESS)
            val activeProcessLimitOffset = if (pointerSize == Long.SIZE_BYTES) 40L else 28L
            limits.set(ValueLayout.JAVA_INT, activeProcessLimitOffset, 1)
            val (configured, error) =
                invokeWithLastError(
                    "SetInformationJobObject",
                    FunctionDescriptor.of(
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT,
                    ),
                    job,
                    JOB_OBJECT_EXTENDED_LIMIT_INFORMATION,
                    limits,
                    limits.byteSize().toInt(),
                )
            if (configured == 0) {
                closeHandle(job)
                throw IOException("The isolated PDF worker job could not be configured (Windows error $error)")
            }
            return job
        }

        private fun assignToWorkerJob(process: MemorySegment) {
            val assigned =
                invoke(
                    "AssignProcessToJobObject",
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
                    jobHandle,
                    process,
                ) as Int
            if (assigned == 0) throw lastError("The isolated PDF worker could not be assigned to its job")
        }

        private fun resumeThread(thread: MemorySegment) {
            val previousCount = invoke("ResumeThread", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS), thread) as Int
            if (previousCount == -1) throw lastError("The isolated PDF worker thread could not be resumed")
        }

        private fun securityAttributes(): MemorySegment {
            val rawSize = pointerSize * 2L + ValueLayout.JAVA_INT.byteSize()
            val size = (rawSize + pointerSize - 1L) / pointerSize * pointerSize
            val attributes = arena.allocate(size, pointerSize.toLong())
            attributes.set(ValueLayout.JAVA_INT, 0, attributes.byteSize().toInt())
            attributes.set(ValueLayout.ADDRESS, pointerSize.toLong(), MemorySegment.NULL)
            attributes.set(ValueLayout.JAVA_INT, pointerSize * 2L, 1)
            return attributes
        }

        private fun createPipe(attributes: MemorySegment): Pipe {
            val read = arena.allocate(ValueLayout.ADDRESS)
            val write = arena.allocate(ValueLayout.ADDRESS)
            val succeeded =
                invoke(
                    "CreatePipe",
                    FunctionDescriptor.of(
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT,
                    ),
                    read,
                    write,
                    attributes,
                    0,
                ) as Int
            if (succeeded == 0) throw lastError("The isolated PDF worker pipes are unavailable")
            return Pipe(read.get(ValueLayout.ADDRESS, 0), write.get(ValueLayout.ADDRESS, 0))
        }

        private fun openErrorStream(
            attributes: MemorySegment,
            errorFile: Path?,
        ): MemorySegment {
            val handle =
                invoke(
                    "CreateFileW",
                    FunctionDescriptor.of(
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                    ),
                    arena.allocateFrom(errorFile?.toString() ?: "NUL", UTF_16LE),
                    GENERIC_WRITE,
                    FILE_SHARE_READ or FILE_SHARE_WRITE,
                    attributes,
                    OPEN_EXISTING,
                    FILE_ATTRIBUTE_NORMAL,
                    MemorySegment.NULL,
                ) as MemorySegment
            if (handle == INVALID_HANDLE_VALUE) throw lastError("The isolated PDF worker error stream is unavailable")
            return handle
        }

        private fun clearInheritance(handle: MemorySegment) {
            val succeeded =
                invoke(
                    "SetHandleInformation",
                    FunctionDescriptor.of(
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_INT,
                    ),
                    handle,
                    HANDLE_FLAG_INHERIT,
                    0,
                ) as Int
            if (succeeded == 0) throw lastError("The isolated PDF worker pipe could not be restricted")
        }

        private fun initializeStartupInfo(
            appContainerSid: MemorySegment,
            stdinHandle: MemorySegment,
            stdoutHandle: MemorySegment,
            stderrHandle: MemorySegment,
        ): MemorySegment {
            val attributeList = createAttributeList()
            try {
                updateSecurityCapabilities(attributeList, appContainerSid)
                updateInheritedHandles(attributeList, stdinHandle, stdoutHandle, stderrHandle)
                return startupInfo(attributeList, stdinHandle, stdoutHandle, stderrHandle)
            } catch (failure: Throwable) {
                deleteProcThreadAttributeList(attributeList)
                throw failure
            }
        }

        private fun createAttributeList(): MemorySegment {
            val requiredSize = arena.allocate(sizeLayout)
            invoke(
                "InitializeProcThreadAttributeList",
                FunctionDescriptor.of(
                    ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT,
                    ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS,
                ),
                MemorySegment.NULL,
                2,
                0,
                requiredSize,
            )
            val size =
                if (pointerSize ==
                    Long.SIZE_BYTES
                ) {
                    requiredSize.get(ValueLayout.JAVA_LONG, 0)
                } else {
                    requiredSize.get(ValueLayout.JAVA_INT, 0).toLong()
                }
            if (size <= 0) throw lastError("The isolated PDF worker process attributes are unavailable")
            val attributeList = arena.allocate(size, pointerSize.toLong())
            val initialized =
                invoke(
                    "InitializeProcThreadAttributeList",
                    FunctionDescriptor.of(
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                    ),
                    attributeList,
                    2,
                    0,
                    requiredSize,
                ) as Int
            if (initialized == 0) throw lastError("The isolated PDF worker process attributes could not be initialized")
            return attributeList
        }

        private fun updateSecurityCapabilities(
            attributeList: MemorySegment,
            appContainerSid: MemorySegment,
        ) {
            val capabilities = arena.allocate(pointerSize * 2L + 8L, pointerSize.toLong())
            capabilities.set(ValueLayout.ADDRESS, 0, appContainerSid)
            capabilities.set(ValueLayout.ADDRESS, pointerSize.toLong(), MemorySegment.NULL)
            capabilities.set(ValueLayout.JAVA_INT, pointerSize * 2L, 0)
            capabilities.set(ValueLayout.JAVA_INT, pointerSize * 2L + 4, 0)
            updateProcessAttribute(attributeList, PROC_THREAD_ATTRIBUTE_SECURITY_CAPABILITIES, capabilities, "process capabilities")
        }

        private fun updateInheritedHandles(
            attributeList: MemorySegment,
            stdinHandle: MemorySegment,
            stdoutHandle: MemorySegment,
            stderrHandle: MemorySegment,
        ) {
            val inheritedHandles = arena.allocate(pointerSize * 3L, pointerSize.toLong())
            inheritedHandles.set(ValueLayout.ADDRESS, 0, stdinHandle)
            inheritedHandles.set(ValueLayout.ADDRESS, pointerSize.toLong(), stdoutHandle)
            inheritedHandles.set(ValueLayout.ADDRESS, pointerSize * 2L, stderrHandle)
            updateProcessAttribute(attributeList, PROC_THREAD_ATTRIBUTE_HANDLE_LIST, inheritedHandles, "handle list")
        }

        private fun updateProcessAttribute(
            attributeList: MemorySegment,
            attribute: Long,
            value: MemorySegment,
            description: String,
        ) {
            val updated =
                invoke(
                    "UpdateProcThreadAttribute",
                    FunctionDescriptor.of(
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT,
                        sizeLayout,
                        ValueLayout.ADDRESS,
                        sizeLayout,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                    ),
                    attributeList,
                    0,
                    attribute,
                    value,
                    value.byteSize(),
                    MemorySegment.NULL,
                    MemorySegment.NULL,
                ) as Int
            if (updated ==
                0
            ) {
                throw IOException("The isolated PDF worker $description could not be configured (Windows error ${lastErrorCode()})")
            }
        }

        private fun startupInfo(
            attributeList: MemorySegment,
            stdinHandle: MemorySegment,
            stdoutHandle: MemorySegment,
            stderrHandle: MemorySegment,
        ): MemorySegment {
            val startupSize = if (pointerSize == Long.SIZE_BYTES) 112 else 72
            val startup = arena.allocate(startupSize.toLong(), pointerSize.toLong())
            startup.set(ValueLayout.JAVA_INT, 0, startupSize)
            val flagsOffset = if (pointerSize == Long.SIZE_BYTES) 60L else 44L
            startup.set(ValueLayout.JAVA_INT, flagsOffset, STARTF_USESTDHANDLES)
            val standardOffset = if (pointerSize == Long.SIZE_BYTES) 80L else 56L
            startup.set(ValueLayout.ADDRESS, standardOffset, stdinHandle)
            startup.set(ValueLayout.ADDRESS, standardOffset + pointerSize, stdoutHandle)
            startup.set(ValueLayout.ADDRESS, standardOffset + pointerSize * 2L, stderrHandle)
            startup.set(ValueLayout.ADDRESS, startupSize - pointerSize.toLong(), attributeList)
            return startup
        }

        private fun deleteAttributeList(startup: MemorySegment) {
            val attributeList = startup.get(ValueLayout.ADDRESS, startup.byteSize() - pointerSize)
            deleteProcThreadAttributeList(attributeList)
            startup.set(ValueLayout.ADDRESS, startup.byteSize() - pointerSize, MemorySegment.NULL)
        }

        private fun deleteProcThreadAttributeList(attributeList: MemorySegment) {
            if (attributeList !=
                MemorySegment.NULL
            ) {
                invoke("DeleteProcThreadAttributeList", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS), attributeList)
            }
        }

        private fun commandLine(
            java: Path,
            arguments: List<String>,
        ): MemorySegment {
            val value = (listOf(java.toString()) + arguments).joinToString(" ", transform = ::quoteWindowsArgument)
            val encoded = arena.allocateFrom(value, UTF_16LE)
            val mutable = arena.allocate(encoded.byteSize(), 2)
            MemorySegment.copy(encoded, 0, mutable, 0, encoded.byteSize())
            return mutable
        }

        private fun environment(workingDirectory: Path): MemorySegment {
            val systemRoot = System.getenv("SystemRoot") ?: throw IOException("The Windows system directory is unavailable")
            // Windows resolves the AppContainer profile through this variable and redirects it for the child.
            val localAppData = System.getenv("LOCALAPPDATA") ?: throw IOException("The Windows local application directory is unavailable")
            val entries =
                listOf(
                    "LOCALAPPDATA=$localAppData",
                    "SystemRoot=$systemRoot",
                    "WINDIR=$systemRoot",
                    "TEMP=$workingDirectory",
                    "TMP=$workingDirectory",
                    "USERPROFILE=$workingDirectory",
                ).sorted()
            val block = entries.joinToString("\u0000", postfix = "\u0000\u0000")
            return arena.allocateFrom(block, UTF_16LE)
        }

        private fun quoteWindowsArgument(argument: String): String {
            if (argument.isNotEmpty() && argument.none { it.isWhitespace() || it == '"' }) return argument
            val result = StringBuilder("\"")
            var backslashes = 0
            for (character in argument) {
                when (character) {
                    '\\' -> backslashes++
                    '"' -> {
                        repeat(backslashes * 2 + 1) { result.append('\\') }
                        result.append('"')
                        backslashes = 0
                    }
                    else -> {
                        repeat(backslashes) { result.append('\\') }
                        result.append(character)
                        backslashes = 0
                    }
                }
            }
            repeat(backslashes * 2) { result.append('\\') }
            return result.append('"').toString()
        }

        private fun invoke(
            name: String,
            descriptor: FunctionDescriptor,
            vararg arguments: Any,
        ): Any? =
            linker
                .downcallHandle(kernel32.find(name).orElseThrow { IOException("Windows API $name is unavailable") }, descriptor)
                .invokeWithArguments(*arguments)

        private fun invokeWithLastError(
            name: String,
            descriptor: FunctionDescriptor,
            vararg arguments: Any,
        ): Pair<Int, Int> =
            Arena.ofConfined().use { stateArena ->
                val captureLayout = Linker.Option.captureStateLayout()
                val lastError = captureLayout.varHandle(MemoryLayout.PathElement.groupElement("GetLastError"))
                val capturedState = stateArena.allocate(captureLayout)
                val result =
                    linker
                        .downcallHandle(
                            kernel32.find(name).orElseThrow { IOException("Windows API $name is unavailable") },
                            descriptor,
                            Linker.Option.captureCallState("GetLastError"),
                        ).invokeWithArguments(capturedState, *arguments) as Int
                val error = lastError.get(capturedState, 0L) as Int
                result to error
            }

        private fun lastError(message: String): IOException = IOException("$message (Windows error ${lastErrorCode()})")

        private fun lastErrorCode(): Int = invoke("GetLastError", FunctionDescriptor.of(ValueLayout.JAVA_INT)) as Int

        private fun quietly(action: () -> Unit) {
            try {
                action()
            } catch (_: Exception) {
                // Preserve the launch failure while closing any handles already created.
            }
        }

        /** The two native handles that make up a unidirectional worker pipe. */
        private data class Pipe(
            /** Parent or child read endpoint, depending on how the pipe is used. */
            val read: MemorySegment,
            /** Parent or child write endpoint, depending on how the pipe is used. */
            val write: MemorySegment,
        )

        /** Native process and primary-thread handles returned by process creation. */
        private data class ProcessInfo(
            /** Process handle retained for lifetime and exit-code queries. */
            val processHandle: MemorySegment,
            /** Primary thread handle retained until the suspended process is resumed. */
            val threadHandle: MemorySegment,
            /** Operating system identifier used by the Process API. */
            val processId: Int,
        )

        companion object {
            private const val ERROR_BROKEN_PIPE = 109
            private const val WAIT_OBJECT_0 = 0
            private const val WAIT_TIMEOUT = 258
            private const val EXTENDED_STARTUP_INFO_PRESENT = 0x0008_0000
            private const val CREATE_UNICODE_ENVIRONMENT = 0x0000_0400
            private const val CREATE_NO_WINDOW = 0x0800_0000
            private const val CREATE_SUSPENDED = 0x0000_0004
            private const val PROC_THREAD_ATTRIBUTE_SECURITY_CAPABILITIES = 0x0002_0009L
            private const val PROC_THREAD_ATTRIBUTE_HANDLE_LIST = 0x0002_0002L
            private const val JOB_OBJECT_EXTENDED_LIMIT_INFORMATION = 9
            private const val JOB_OBJECT_LIMIT_ACTIVE_PROCESS = 0x0000_0008
            private const val JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE = 0x0000_2000
            private const val STARTF_USESTDHANDLES = 0x0000_0100
            private const val HANDLE_FLAG_INHERIT = 0x0000_0001
            private const val GENERIC_WRITE = 0x4000_0000
            private const val FILE_SHARE_READ = 0x0000_0001
            private const val FILE_SHARE_WRITE = 0x0000_0002
            private const val OPEN_EXISTING = 3
            private const val FILE_ATTRIBUTE_NORMAL = 0x0000_0080
            private val INVALID_HANDLE_VALUE = MemorySegment.ofAddress(-1L)
        }
    }
}
