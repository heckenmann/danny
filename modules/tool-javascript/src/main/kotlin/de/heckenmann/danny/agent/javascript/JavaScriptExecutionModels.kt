/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.javascript

import de.heckenmann.danny.agent.CancellationToken
import de.heckenmann.danny.agent.tools.DEFAULT_TOOL_TIMEOUT_SECONDS
import de.heckenmann.danny.agent.tools.api.ToolDefinition

/** Limits applied to one untrusted JavaScript execution. */
data class JavaScriptExecutionLimits(
    /** Maximum duration of one script execution in milliseconds. */
    val timeoutMillis: Long = DEFAULT_TOOL_TIMEOUT_SECONDS * 1_000L,
    /** Maximum number of characters allowed in the serialized script result. */
    val maxResultCharacters: Int = 500_000,
    /** Maximum UTF-8 bytes copied from one workspace file into JavaScript. */
    val maxWorkspaceReadBytes: Long = 256L * 1024L * 1024L,
    /** Maximum aggregate UTF-8 bytes copied from workspace files into JavaScript. */
    val maxWorkspaceReadTotalBytes: Long = 512L * 1024L * 1024L,
    /** Maximum JSON-compatible tool argument characters materialized from JavaScript. */
    val maxToolArgumentCharacters: Int = 256 * 1024 * 1024,
    /** Total number of tool invocations allowed in one execution. */
    val maxToolCalls: Int = 32,
    /** Maximum number of tool invocations running at the same time. */
    val maxConcurrentToolCalls: Int = 4,
    /** Maximum independent calls in one guest batch. */
    val maxBatchItems: Int = 32,
    /** Maximum bytes written by one workspace write. */
    val maxWorkspaceWriteBytes: Long = 50L * 1024L * 1024L,
    /** Maximum bytes the execution may store in its workspace. */
    val maxWorkspaceBytes: Long = 100L * 1024L * 1024L,
    /** Number of console entries the execution may retain. */
    val maxLogEntries: Int = 100,
    /** Maximum number of characters retained for console output. */
    val maxLogCharacters: Int = 10_000,
)

/** Result of a hardened JavaScript workspace write. */
data class JavaScriptWorkspaceWriteResult(
    /** Path of the written file relative to the managed workspace root. */
    val relativePath: String,
    /** Persisted length of the written file in bytes. */
    val sizeBytes: Long,
    /** Media type assigned to the written file. */
    val mimeType: String,
)

/** Content read through the hardened workspace boundary. */
data class JavaScriptWorkspaceReadResult(
    /** Path of the file read, relative to the managed workspace root. */
    val relativePath: String,
    /** UTF-8 text returned from the bounded file read. */
    val content: String,
    /** Length of the source file in bytes. */
    val sizeBytes: Long,
)

/** Signals that a workspace file exceeds the byte budget allowed for JavaScript. */
class JavaScriptWorkspaceReadLimitExceededException : RuntimeException()

/** Result of a hardened JavaScript workspace deletion. */
data class JavaScriptWorkspaceDeleteResult(
    /** Workspace-relative path targeted for deletion. */
    val relativePath: String,
    /** Whether a file was actually removed at that path. */
    val deleted: Boolean,
)

/** Reads and mutates workspace files without exposing host filesystem APIs. */
fun interface JavaScriptWorkspaceWriter {
    /**
     * Write UTF-8 text to a workspace-relative path.
     *
     * @param relativePath target path below the managed workspace root
     * @param content complete UTF-8 text to write
     * @return persisted workspace metadata
     */
    fun write(
        relativePath: String,
        content: String,
    ): JavaScriptWorkspaceWriteResult

    /** Read a bounded UTF-8 workspace file without exposing host filesystem APIs. */
    fun read(
        relativePath: String,
        maxBytes: Long,
    ): JavaScriptWorkspaceReadResult = throw UnsupportedOperationException("Workspace reads are not available")

    /** Delete a workspace-relative file. */
    fun delete(relativePath: String): JavaScriptWorkspaceDeleteResult =
        throw UnsupportedOperationException("Workspace deletes are not available")
}

/** Request passed to the JavaScript execution service. */
data class JavaScriptExecutionRequest(
    /** Guest JavaScript source submitted for this execution. */
    val source: String,
    /** Tool identifiers that this request may invoke. */
    val enabledTools: Set<String>,
    /** Request-scoped context passed to the tool execution service. */
    val requestContext: Map<String, Any> = emptyMap(),
    /** Optional signal for stopping the execution. */
    val cancellationToken: CancellationToken? = null,
    /** Budgets enforced for this particular execution. */
    val limits: JavaScriptExecutionLimits = JavaScriptExecutionLimits(),
    /** Invocation-local observer; never included in model context or persisted history. */
    val onLogs: (List<JavaScriptLogEntry>) -> Unit = {},
)

/** Safe error categories returned by the JavaScript execution tool. */
enum class JavaScriptErrorCategory {
    SYNTAX,
    RUNTIME,
    TOOL_ACCESS,
    TOOL_ARGUMENTS,
    TOOL_FAILURE,
    TIMEOUT,
    LIMIT_EXCEEDED,
    CANCELLED,
    INTERNAL,
}

/** Diagnostic entry collected by the sandbox console implementation. */
data class JavaScriptLogEntry(
    /** Console severity chosen for the record. */
    val level: String,
    /** Text emitted by the sandbox console. */
    val message: String,
)

/** Result returned by the execution service before tool serialization. */
data class JavaScriptExecutionResult(
    /** Script return value before it is serialized for the tool caller. */
    val value: Any?,
    /** Retained console entries returned with the execution result. */
    val logs: List<JavaScriptLogEntry> = emptyList(),
)

/** Failure raised at the JavaScript/tool boundary with a model-safe message. */
class JavaScriptExecutionException(
    val category: JavaScriptErrorCategory,
    override val message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/** Read-only metadata exposed by the request-scoped JavaScript tool API. */
data class JavaScriptToolDescription(
    /** Canonical name by which the guest calls the tool. */
    val name: String,
    /** Tool description available to the guest when discovering its capabilities. */
    val description: String,
    /** JSON schema describing valid tool arguments. */
    val inputSchema: String,
)

/** Converts a tool definition into metadata safe for a guest runtime. */
fun ToolDefinition.toJavaScriptDescription(): JavaScriptToolDescription =
    JavaScriptToolDescription(
        name = name,
        description = description,
        inputSchema = inputSchema,
    )
