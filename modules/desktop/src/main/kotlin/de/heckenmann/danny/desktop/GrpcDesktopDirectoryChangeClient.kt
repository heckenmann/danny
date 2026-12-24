/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import de.heckenmann.danny.protocol.DirectoryChangeEvent
import de.heckenmann.danny.protocol.DirectoryChangePort
import de.heckenmann.danny.protocol.GrantedDirectoryBrowserEntry
import de.heckenmann.danny.protocol.GrantedDirectoryBrowserPort
import de.heckenmann.danny.protocol.isNormalizedDirectoryChangePath
import de.heckenmann.danny.protocol.toDirectoryChanges
import de.heckenmann.danny.protocol.v1.DesktopDirectoryChangeBatch
import de.heckenmann.danny.protocol.v1.DesktopDirectoryGrantAdministrationServiceGrpc
import de.heckenmann.danny.protocol.v1.DesktopDirectoryWatchRequest
import de.heckenmann.danny.protocol.v1.DesktopGrantedDirectoryRequest
import io.grpc.Channel
import io.grpc.stub.ClientCallStreamObserver
import io.grpc.stub.ClientResponseObserver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.channels.Channel as CoroutineChannel

/** Uses one response of demand per completed consumer delivery. */
internal class GrpcDesktopDirectoryChangeClient(
    channel: Channel,
) : DirectoryChangePort,
    GrantedDirectoryBrowserPort {
    private val stub = DesktopDirectoryGrantAdministrationServiceGrpc.newStub(channel)
    private val blocking = DesktopDirectoryGrantAdministrationServiceGrpc.newBlockingStub(channel)

    override fun listGrantedDirectory(
        grantId: String,
        relativeDirectory: String,
    ): List<GrantedDirectoryBrowserEntry> {
        val request =
            DesktopGrantedDirectoryRequest
                .newBuilder()
                .setGrantId(grantId)
                .setRelativeDirectory(relativeDirectory)
                .build()
        return blocking.listGrantedDirectory(request).entriesList.map { entry ->
            require(
                isNormalizedDirectoryChangePath(entry.relativePath) && entry.relativePath.substringBeforeLast('/', "") == relativeDirectory,
            )
            GrantedDirectoryBrowserEntry(entry.relativePath, entry.directory, entry.sizeBytes.takeIf { entry.hasSizeBytes() })
        }
    }

    override fun watchDirectoryChanges(grantId: String): Flow<List<DirectoryChangeEvent>> =
        flow {
            val request = DesktopDirectoryWatchRequest.newBuilder().setGrantId(grantId).build()
            val observer = DirectoryChangeResponse()
            try {
                stub.watchDirectoryChanges(request, observer)
                for (response in observer.responses) {
                    emit(response.toDirectoryChanges(grantId))
                    observer.requestNext()
                }
            } finally {
                observer.cancel()
            }
        }
}

private class DirectoryChangeResponse : ClientResponseObserver<DesktopDirectoryWatchRequest, DesktopDirectoryChangeBatch> {
    val responses = CoroutineChannel<DesktopDirectoryChangeBatch>(1)

    @Volatile
    private var call: ClientCallStreamObserver<DesktopDirectoryWatchRequest>? = null

    override fun beforeStart(requestStream: ClientCallStreamObserver<DesktopDirectoryWatchRequest>) {
        call = requestStream
        requestStream.disableAutoRequestWithInitial(1)
    }

    override fun onNext(value: DesktopDirectoryChangeBatch) {
        if (responses.trySend(value).isFailure) {
            responses.close(IllegalStateException("Directory stream exceeded response demand"))
            call?.cancel("Unexpected directory response", null)
        }
    }

    override fun onError(error: Throwable) {
        responses.close(error)
    }

    override fun onCompleted() {
        responses.close()
    }

    fun requestNext() {
        call?.request(1)
    }

    fun cancel() {
        responses.cancel()
        call?.cancel("Directory stream collection ended", null)
    }
}
