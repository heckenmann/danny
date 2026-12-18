/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.AnnotatedToolInput
import de.heckenmann.danny.agent.tools.api.ToolDefinition
import de.heckenmann.danny.agent.tools.api.ToolId
import de.heckenmann.danny.agent.tools.api.ToolInputAdditionalProperties
import de.heckenmann.danny.agent.tools.api.ToolInputContract
import de.heckenmann.danny.agent.tools.api.ToolInputField
import de.heckenmann.danny.agent.tools.api.ToolResult
import de.heckenmann.danny.branding.APP_NAME
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Tests one TCP connection from the Danny server to one explicit host and port. */
@AgentTool
class NetworkTcpTool(
    private val probe: TcpConnectionProbe,
) : DannyTool {
    override val definition =
        ToolDefinition(
            id = TOOL_ID,
            name = TOOL_ID.toFunctionName(),
            description =
                "Check one TCP connection from the $APP_NAME server to a host and port. " +
                    "This does not scan port ranges. family may be auto, ipv4, or ipv6. " +
                    "Input: {\"host\":\"example.org\",\"port\":443,\"family\":\"auto\"}.",
            input = networkTcpToolInput,
        )

    override fun execute(
        inputJson: String,
        context: Map<String, Any>,
    ): ToolResult {
        val input = parseObject(inputJson)
        val host =
            runCatching { normalizeNetworkHost(input.requiredString("host")) }
                .getOrElse { return failure(TOOL_ID.value, "Invalid host. Supply a hostname or IP address, not a URL or path.") }
        val port = input.int("port") ?: return failure(TOOL_ID.value, "Invalid port. Supply one port from 1 to 65535.")
        if (port !in 1..MAX_PORT) return failure(TOOL_ID.value, "Invalid port. Supply one port from 1 to 65535.")
        val family = input.string("family")?.lowercase() ?: "auto"
        if (family !in ADDRESS_FAMILIES) return failure(TOOL_ID.value, "Invalid family. Use auto, ipv4, or ipv6.")

        val outcome = probe.connect(host, port, family)
        val data =
            buildJsonObject {
                put("host", host)
                put("port", port)
                put("family", family)
                putJsonArray("resolvedAddresses") { outcome.resolvedAddresses.forEach { add(JsonPrimitive(it)) } }
                outcome.connectedAddress?.let { put("connectedAddress", it) }
                put("connected", outcome.connected)
                put("durationMillis", outcome.durationMillis)
                outcome.failureCategory?.let { put("failureCategory", it) }
            }
        return ToolResult(TOOL_ID.value, true, data.toString(), data = data)
    }

    private companion object {
        val TOOL_ID = ToolId("network:tcp")
        val ADDRESS_FAMILIES = setOf("auto", "ipv4", "ipv6")
        const val MAX_PORT = 65535
    }
}

/** Normalized result of one bounded TCP connection attempt. */
data class TcpProbeOutcome(
    /** All resolved candidate addresses considered for this single target. */
    val resolvedAddresses: List<String>,
    /** Address that accepted the connection, when successful. */
    val connectedAddress: String?,
    /** Whether a TCP connection was established. */
    val connected: Boolean,
    /** Total elapsed time in milliseconds. */
    val durationMillis: Long,
    /** Stable lower-case failure category, if no connection succeeded. */
    val failureCategory: String?,
)

/** Performs a single-host TCP diagnostic and normalizes connection outcomes. */
fun interface TcpConnectionProbe {
    /** Check one validated host, port, and address-family selection. */
    fun connect(
        host: String,
        port: Int,
        family: String,
    ): TcpProbeOutcome
}

private val networkTcpToolInput = AnnotatedToolInput(NetworkTcpToolInput::class.java)

@ToolInputContract(
    additionalProperties = ToolInputAdditionalProperties.DENY,
)
private class NetworkTcpToolInput(
    @ToolInputField(required = true)
    val host: String,
    @ToolInputField(required = true, minimum = "1", maximum = "65535")
    val port: Int,
    @ToolInputField(choices = ["auto", "ipv4", "ipv6"])
    val family: String?,
)
