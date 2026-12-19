/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.agent.DesktopChangeReference
import io.grpc.ForwardingServerCall
import io.grpc.Metadata
import io.grpc.ServerCall
import io.grpc.ServerCallHandler
import io.grpc.ServerInterceptor
import io.grpc.Status
import org.springframework.stereotype.Component

/** Records successful shared-state operations at the desktop boundary without retaining payloads. */
@Component
class DesktopChangeInterceptor :
    ServerInterceptor,
    DesktopChangeReference {
    private val recent = ArrayDeque<Pair<String, String>>()
    private var sequence = 0L

    override fun summary(workerTools: Set<String>?): String =
        synchronized(recent) {
            recent
                .filter { (service, _) ->
                    workerTools == null || workerGrants[service]?.let { it in workerTools } == true
                }.joinToString(", ") { it.second }
        }

    override fun <ReqT, RespT> interceptCall(
        call: ServerCall<ReqT, RespT>,
        headers: Metadata,
        next: ServerCallHandler<ReqT, RespT>,
    ): ServerCall.Listener<ReqT> {
        val method = call.methodDescriptor.fullMethodName.substringAfterLast('.')
        val service = method.substringBefore('/').removePrefix("Desktop").removeSuffix("Service")
        val action = method.substringAfter('/')
        if (action !in operations[service].orEmpty()) return next.startCall(call, headers)
        val tracked =
            /** Publishes only after a successful RPC, before the next request can observe its result. */
            object : ForwardingServerCall.SimpleForwardingServerCall<ReqT, RespT>(call) {
                override fun close(
                    status: Status,
                    trailers: Metadata,
                ) {
                    if (status.isOk) record(service, action)
                    super.close(status, trailers)
                }
            }
        return next.startCall(tracked, headers)
    }

    private fun record(
        service: String,
        action: String,
    ) = synchronized(recent) {
        if (recent.size == 12) recent.removeFirst()
        recent.addLast(service to "#${++sequence} $service.$action")
    }

    private companion object {
        val workerGrants =
            mapOf(
                "Canvas" to "canvas",
                "Todo" to "todos",
                "WorkspaceLayout" to "workspace:layout",
                "WorkspaceFile" to "workspace:file",
            )
        val operations =
            mapOf(
                "Canvas" to
                    (
                        "Clear Undo Redo ApplyMindMapCommand DrawText DrawRect DrawLine DrawStroke DrawCircle ImportSvg InsertImage " +
                            "ReportView SelectFigures SelectAt MoveFigure ResizeFigure DeleteSelectedFigures ApplyEdit SaveDocument OpenDocument"
                    ).split(' '),
                "Todo" to
                    (
                        "Add AddContract UpdateDescription Update UpdateStatus UpdateAssignedAgent " +
                            "Start Stop StartAll StopAll Reorder Remove"
                    ).split(
                        ' ',
                    ),
                "Agent" to "Create Update Delete PauseAll ResumeAll Pause Resume SetMainAgentTool".split(' '),
                "WorkspaceFile" to
                    (
                        "CreateDirectory PauseDownload ResumeDownload CancelDownload RenameFile DeleteFile DeleteDirectory " +
                            "ImportFile CreateManagedFile"
                    ).split(' '),
                "WorkspaceLayout" to listOf("Apply"),
                "Reference" to listOf("ReplaceMemory", "CreateSkill", "UpdateSkill", "DeleteSkill"),
                "Settings" to listOf("SaveSettings", "SaveSection", "SelectModel", "SetFavorite"),
                "Provider" to
                    (
                        "SetActiveProvider SetActiveSelection SaveProvider ReplaceProfiles ReplaceTaskModelAssignments " +
                            "DeleteProvider SignOutDirectProvider"
                    ).split(' '),
                "Conversation" to listOf("DeleteMessage", "UpdateMessage", "SavePreferences"),
                "Onboarding" to listOf("Finish", "CreateAgent", "Complete"),
                "DirectoryGrantAdministration" to
                    listOf(
                        "AddServerGrant",
                        "AddClientGrant",
                        "UpdateGrant",
                        "RemoveGrant",
                        "RevokeDirectoryGrant",
                    ),
                "Administration" to listOf("SetTerminalEnabled", "ImportCa", "RemoveCertificate", "ImportEndpointCertificates"),
            )
    }
}
