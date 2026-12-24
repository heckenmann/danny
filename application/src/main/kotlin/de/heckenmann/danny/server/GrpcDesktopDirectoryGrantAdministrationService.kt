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
import de.heckenmann.danny.protocol.isNormalizedDirectoryChangePath
import de.heckenmann.danny.protocol.toDesktopRpcFailure
import de.heckenmann.danny.protocol.v1.DesktopDirectoryChangeBatch
import de.heckenmann.danny.protocol.v1.DesktopDirectoryGrantAdministrationServiceGrpc
import de.heckenmann.danny.protocol.v1.DesktopDirectoryGrantAdministrationValue
import de.heckenmann.danny.protocol.v1.DesktopDirectoryWatchRequest
import de.heckenmann.danny.protocol.v1.DesktopGrantedDirectoryEntry
import de.heckenmann.danny.protocol.v1.DesktopGrantedDirectoryListing
import de.heckenmann.danny.protocol.v1.DesktopGrantedDirectoryRequest
import de.heckenmann.danny.workspace.ClientDirectoryCapabilityRegistry
import de.heckenmann.danny.workspace.DannyProtectedDirectoryPolicy
import de.heckenmann.danny.workspace.DirectoryGrantService
import io.grpc.Status
import io.grpc.stub.ServerCallStreamObserver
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
    private val watches: DesktopDirectoryWatchStreams? = null,
    private val directoryGrants: DirectoryGrantService? = null,
) : DesktopDirectoryGrantAdministrationServiceGrpc.DesktopDirectoryGrantAdministrationServiceImplBase(),
    DesktopOnlyGrpcService {
    private val local by lazy { localDirectoryAccess ?: LocalClientDirectoryGrantAdministrationPort(capabilities, protectedDirectories) }

    override fun watchDirectoryChanges(
        request: DesktopDirectoryWatchRequest,
        responseObserver: StreamObserver<DesktopDirectoryChangeBatch>,
    ) {
        val stream = responseObserver as? ServerCallStreamObserver<DesktopDirectoryChangeBatch>
        when {
            request.grantId.isBlank() || request.grantId.length > 128 ->
                responseObserver.onError(Status.INVALID_ARGUMENT.asRuntimeException())
            stream == null || watches == null -> responseObserver.onError(Status.UNAVAILABLE.asRuntimeException())
            else -> watches.open(request.grantId, stream)
        }
    }

    override fun listGrantedDirectory(
        request: DesktopGrantedDirectoryRequest,
        responseObserver: StreamObserver<DesktopGrantedDirectoryListing>,
    ) {
        val grants = directoryGrants
        if (grants == null) {
            responseObserver.onError(Status.UNAVAILABLE.asRuntimeException())
            return
        }
        if (request.grantId.isBlank() ||
            request.grantId.length > 128 ||
            (request.relativeDirectory.isNotEmpty() && !isNormalizedDirectoryChangePath(request.relativeDirectory))
        ) {
            responseObserver.onError(Status.INVALID_ARGUMENT.asRuntimeException())
            return
        }
        val listing =
            try {
                val entries =
                    grants.list(request.grantId, request.relativeDirectory).map { entry ->
                        require(
                            isNormalizedDirectoryChangePath(entry.path) &&
                                entry.path.substringBeforeLast('/', "") == request.relativeDirectory,
                        )
                        DesktopGrantedDirectoryEntry
                            .newBuilder()
                            .setRelativePath(entry.path)
                            .setDirectory(entry.directory)
                            .apply {
                                entry.sizeBytes?.takeIf { !entry.directory && it >= 0 }?.let(::setSizeBytes)
                            }.build()
                    }
                DesktopGrantedDirectoryListing.newBuilder().addAllEntries(entries).build()
            } catch (_: Exception) {
                // Never send filesystem errors that could include an absolute path.
                responseObserver.onError(
                    Status.FAILED_PRECONDITION.withDescription("Granted directory is unavailable").asRuntimeException(),
                )
                return
            }
        if (listing.serializedSize > 3 * 1024 * 1024) {
            responseObserver.onError(Status.RESOURCE_EXHAUSTED.asRuntimeException())
            return
        }
        responseObserver.onNext(listing)
        responseObserver.onCompleted()
    }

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
