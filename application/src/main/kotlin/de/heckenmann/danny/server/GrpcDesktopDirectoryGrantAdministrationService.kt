/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.protocol.ClientDirectoryCapabilityRegistration
import de.heckenmann.danny.protocol.ClientDirectoryGrantAdministrationPort
import de.heckenmann.danny.protocol.DesktopClientGrant
import de.heckenmann.danny.protocol.DesktopDirectoryChildren
import de.heckenmann.danny.protocol.DesktopPrepareGrant
import de.heckenmann.danny.protocol.DesktopReactivateGrant
import de.heckenmann.danny.protocol.DesktopServerGrant
import de.heckenmann.danny.protocol.DesktopUpdateGrant
import de.heckenmann.danny.protocol.DirectoryGrantAdministrationPort
import de.heckenmann.danny.protocol.toDesktopRpcFailure
import de.heckenmann.danny.protocol.v1.DesktopDirectoryGrantAdministrationServiceGrpc
import de.heckenmann.danny.protocol.v1.DesktopDirectoryGrantAdministrationValue
import de.heckenmann.danny.workspace.ClientDirectoryCapabilityRegistry
import de.heckenmann.danny.workspace.DannyProtectedDirectoryPolicy
import io.grpc.stub.StreamObserver
import kotlinx.serialization.json.Json
import org.springframework.stereotype.Component

/** Keeps directorygrantadministration operations behind the same-process desktop transport. */
@Component
class GrpcDesktopDirectoryGrantAdministrationService(
    private val port: DirectoryGrantAdministrationPort,
    capabilities: ClientDirectoryCapabilityRegistry,
    protectedDirectories: DannyProtectedDirectoryPolicy,
    localDirectoryAccess: ClientDirectoryGrantAdministrationPort? = null,
) : DesktopDirectoryGrantAdministrationServiceGrpc.DesktopDirectoryGrantAdministrationServiceImplBase(),
    DesktopOnlyGrpcService {
    private val local by lazy { localDirectoryAccess ?: LocalClientDirectoryGrantAdministrationPort(capabilities, protectedDirectories) }

    override fun listGrants(
        request: DesktopDirectoryGrantAdministrationValue,
        responseObserver: StreamObserver<DesktopDirectoryGrantAdministrationValue>,
    ) = respond(responseObserver) { port.listGrants() }

    override fun listServerDirectoryRoots(
        request: DesktopDirectoryGrantAdministrationValue,
        responseObserver: StreamObserver<DesktopDirectoryGrantAdministrationValue>,
    ) = respond(responseObserver) { port.listServerDirectoryRoots(Json.decodeFromString<String?>(request.json)) }

    override fun listServerDirectoryChildren(
        request: DesktopDirectoryGrantAdministrationValue,
        responseObserver: StreamObserver<DesktopDirectoryGrantAdministrationValue>,
    ) = respond(responseObserver) {
        val input = Json.decodeFromString<DesktopDirectoryChildren>(request.json)
        port.listServerDirectoryChildren(input.selectionId, input.pageToken)
    }

    override fun addServerGrant(
        request: DesktopDirectoryGrantAdministrationValue,
        responseObserver: StreamObserver<DesktopDirectoryGrantAdministrationValue>,
    ) = respond(responseObserver) {
        val input = Json.decodeFromString<DesktopServerGrant>(request.json)
        port.addServerGrant(input.selectionId, input.displayName, input.mode)
    }

    override fun addClientGrant(
        request: DesktopDirectoryGrantAdministrationValue,
        responseObserver: StreamObserver<DesktopDirectoryGrantAdministrationValue>,
    ) = respond(responseObserver) {
        val input = Json.decodeFromString<DesktopClientGrant>(request.json)
        port.addClientGrant(input.registration, input.displayName, input.mode)
    }

    override fun reactivateClientGrant(
        request: DesktopDirectoryGrantAdministrationValue,
        responseObserver: StreamObserver<DesktopDirectoryGrantAdministrationValue>,
    ) = respond(responseObserver) { port.reactivateClientGrant(Json.decodeFromString<ClientDirectoryCapabilityRegistration>(request.json)) }

    override fun updateGrant(
        request: DesktopDirectoryGrantAdministrationValue,
        responseObserver: StreamObserver<DesktopDirectoryGrantAdministrationValue>,
    ) = respond(responseObserver) {
        val input = Json.decodeFromString<DesktopUpdateGrant>(request.json)
        port.updateGrant(input.id, input.displayName, input.mode)
    }

    override fun removeGrant(
        request: DesktopDirectoryGrantAdministrationValue,
        responseObserver: StreamObserver<DesktopDirectoryGrantAdministrationValue>,
    ) = respond(responseObserver) { port.removeGrant(Json.decodeFromString<String>(request.json)) }

    override fun prepareDirectoryGrant(
        request: DesktopDirectoryGrantAdministrationValue,
        responseObserver: StreamObserver<DesktopDirectoryGrantAdministrationValue>,
    ) = respond(responseObserver) {
        val input = Json.decodeFromString<DesktopPrepareGrant>(request.json)
        local.prepareDirectoryGrant(input.absolutePath, input.mode)
    }

    override fun reactivateDirectoryGrant(
        request: DesktopDirectoryGrantAdministrationValue,
        responseObserver: StreamObserver<DesktopDirectoryGrantAdministrationValue>,
    ) = respond(responseObserver) {
        val input = Json.decodeFromString<DesktopReactivateGrant>(request.json)
        local.reactivateDirectoryGrant(input.grantId, input.absolutePath, input.mode)
    }

    override fun revokeDirectoryGrant(
        request: DesktopDirectoryGrantAdministrationValue,
        responseObserver: StreamObserver<DesktopDirectoryGrantAdministrationValue>,
    ) = respond(responseObserver) { local.revokeDirectoryGrant(Json.decodeFromString<String>(request.json)) }

    private inline fun <reified T> payload(value: T): DesktopDirectoryGrantAdministrationValue =
        DesktopDirectoryGrantAdministrationValue.newBuilder().setJson(Json.encodeToString(value)).build()

    private inline fun <reified T> respond(
        observer: StreamObserver<DesktopDirectoryGrantAdministrationValue>,
        operation: () -> T,
    ) {
        val result =
            try {
                payload(operation())
            } catch (failure: Exception) {
                observer.onError(failure.toDesktopRpcFailure())
                return
            }
        observer.onNext(result)
        observer.onCompleted()
    }
}
