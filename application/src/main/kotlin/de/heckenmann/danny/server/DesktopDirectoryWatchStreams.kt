/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.protocol.toDirectoryChangeBatch
import de.heckenmann.danny.protocol.v1.DesktopDirectoryChangeBatch
import de.heckenmann.danny.workspace.DirectoryWatchAdmission
import de.heckenmann.danny.workspace.DirectoryWatchConsumer
import de.heckenmann.danny.workspace.DirectoryWatchEventSource
import de.heckenmann.danny.workspace.DirectoryWatchRejection
import io.grpc.Status
import io.grpc.stub.ServerCallStreamObserver
import org.springframework.stereotype.Component
import java.util.concurrent.atomic.AtomicBoolean

/** Adapts the shared application event source to a desktop-only gRPC response. */
@Component
class DesktopDirectoryWatchStreams internal constructor(
    private val source: DirectoryWatchEventSource,
) {
    /** Attach a read-only stream to the grant's current in-process observation. */
    internal fun open(
        grantId: String,
        stream: ServerCallStreamObserver<DesktopDirectoryChangeBatch>,
    ) {
        val activated = AtomicBoolean()
        val consumer =
            DirectoryWatchConsumer(
                ready = { activated.get() && !stream.isCancelled && stream.isReady },
                receive = { changes -> if (!stream.isCancelled) stream.onNext(changes.toDirectoryChangeBatch()) },
                finish = { failure ->
                    if (!stream.isCancelled) {
                        if (failure == null) stream.onCompleted() else stream.onError(Status.UNAVAILABLE.asRuntimeException())
                    }
                },
            )
        when (val admission = source.subscribe(grantId, consumer)) {
            is DirectoryWatchAdmission.Rejected -> stream.onError(admission.reason.toStatus().asRuntimeException())
            is DirectoryWatchAdmission.Accepted -> {
                stream.setOnCancelHandler(admission::close)
                stream.setOnReadyHandler(admission::requestDrain)
                activated.set(true)
                if (stream.isCancelled) admission.close() else admission.requestDrain()
            }
        }
    }

    private fun DirectoryWatchRejection.toStatus(): Status =
        when (this) {
            DirectoryWatchRejection.DENIED -> Status.PERMISSION_DENIED
            DirectoryWatchRejection.CAPACITY -> Status.RESOURCE_EXHAUSTED
            DirectoryWatchRejection.UNAVAILABLE -> Status.UNAVAILABLE
        }
}
