/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.codex

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** JSON-RPC message received from the Codex app server. */
internal sealed interface CodexRpcMessage {
    /** JSON-RPC response correlated with a client request. */
    data class Response(
        /** Identifier of the client request this response answers. */
        val id: JsonElement,
        /** Successful response payload, or null when the server returned an error. */
        val result: JsonObject?,
        /** Server error payload, or null for a response without an error. */
        val error: JsonObject?,
    ) : CodexRpcMessage

    /** JSON-RPC request initiated by the Codex app server. */
    data class Request(
        /** Server request identifier that the client must echo in its response. */
        val id: JsonElement,
        /** JSON-RPC operation requested by the app server. */
        val method: String,
        /** Arguments supplied by the app server for this operation. */
        val params: JsonObject,
    ) : CodexRpcMessage

    /** JSON-RPC notification initiated by the Codex app server. */
    data class Notification(
        /** Name of the notification emitted by the app server. */
        val method: String,
        /** Payload sent with the notification. */
        val params: JsonObject,
    ) : CodexRpcMessage
}

internal fun jsonRpcRequest(
    id: JsonPrimitive,
    method: String,
    params: JsonObject,
): JsonObject =
    kotlinx.serialization.json.buildJsonObject {
        put("jsonrpc", JsonPrimitive("2.0"))
        put("id", id)
        put("method", JsonPrimitive(method))
        put("params", params)
    }

internal fun jsonRpcNotification(
    method: String,
    params: JsonObject,
): JsonObject =
    kotlinx.serialization.json.buildJsonObject {
        put("jsonrpc", JsonPrimitive("2.0"))
        put("method", JsonPrimitive(method))
        put("params", params)
    }

internal fun jsonRpcSuccess(
    id: JsonElement,
    result: JsonObject,
): JsonObject =
    kotlinx.serialization.json.buildJsonObject {
        put("jsonrpc", JsonPrimitive("2.0"))
        put("id", id)
        put("result", result)
    }

internal fun jsonRpcFailure(
    id: JsonElement,
    code: Int,
    message: String,
): JsonObject =
    kotlinx.serialization.json.buildJsonObject {
        put("jsonrpc", JsonPrimitive("2.0"))
        put("id", id)
        put(
            "error",
            kotlinx.serialization.json.buildJsonObject {
                put("code", JsonPrimitive(code))
                put("message", JsonPrimitive(message))
            },
        )
    }
