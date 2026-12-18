/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Version negotiated by desktop clients and Danny servers. */
object ProtocolVersion {
    /** Current wire contract version. */
    const val CURRENT = "v9"
}

/** Stable operation error categories exposed by the transport boundary. */
enum class ProtocolErrorCode {
    /** The client and server cannot use the same protocol version. */
    INCOMPATIBLE_PROTOCOL,

    /** The server is not ready to handle a request. */
    NOT_READY,

    /** The request was cancelled by the client. */
    CANCELLED,

    /** The connection ended before the operation completed. */
    CONNECTION_LOST,

    /** The operation failed without a retry-safe classification. */
    OPERATION_FAILED,
}

/** User-safe error category rendered by presentation clients. */
enum class ProtocolErrorCategory {
    PROVIDER,
    WORKSPACE,
    CANVAS,
    TOOL,
    PERSISTENCE,
    UNKNOWN,
}

/** Structured operation error independent from Spring and UI implementations. */
@Serializable
data class UserFacingError(
    /** Presentation category used to group or render the error. */
    val category: ProtocolErrorCategory,
    /** Short user-facing description of what failed. */
    val summary: String,
    /** Additional user-facing context for the failed operation. */
    val detail: String,
    /** Whether the caller may offer to try the operation again. */
    val retryable: Boolean = false,
)
