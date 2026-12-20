/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import com.google.protobuf.ByteString
import de.heckenmann.danny.protocol.LocalSkillBundle
import de.heckenmann.danny.protocol.LocalSkillBundleLimits
import de.heckenmann.danny.protocol.LocalSkillImportPort
import de.heckenmann.danny.protocol.LocalSkillPreview
import de.heckenmann.danny.protocol.LocalSkillReplacement
import de.heckenmann.danny.protocol.v1.DesktopSkillImportServiceGrpc
import de.heckenmann.danny.protocol.v1.LocalSkillImportEntry
import de.heckenmann.danny.protocol.v1.LocalSkillImportFrame
import de.heckenmann.danny.protocol.v1.LocalSkillImportHeader
import de.heckenmann.danny.protocol.v1.LocalSkillImportReplacement
import de.heckenmann.danny.protocol.v1.LocalSkillImportResult
import io.grpc.Channel
import io.grpc.stub.ClientCallStreamObserver
import io.grpc.stub.ClientResponseObserver
import io.grpc.stub.StreamObserver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.Channel as SignalChannel

/** Streams the picked snapshot over the embedded channel, without exposing its host path. */
internal class GrpcDesktopSkillImportClient(
    channel: Channel,
) : LocalSkillImportPort {
    private val async = DesktopSkillImportServiceGrpc.newStub(channel)

    override suspend fun preview(bundle: LocalSkillBundle): LocalSkillPreview {
        val value = send(bundle, header(bundle).build(), deadlineStub()::preview)
        return LocalSkillPreview(
            value.name,
            value.description,
            value.fingerprint,
            value.entryCount,
            value.totalBytes,
            value.existingImport.takeIf { value.hasExistingImport() }?.let {
                LocalSkillReplacement(it.skillId, it.expectedRevision)
            },
        )
    }

    override suspend fun confirm(
        bundle: LocalSkillBundle,
        fingerprint: String,
        replacement: LocalSkillReplacement?,
    ): String {
        val metadata = header(bundle).setPreviewFingerprint(fingerprint)
        if (replacement != null) {
            metadata.setReplacement(
                LocalSkillImportReplacement
                    .newBuilder()
                    .setSkillId(replacement.skillId)
                    .setExpectedRevision(replacement.expectedRevision),
            )
        }
        val value: LocalSkillImportResult = send(bundle, metadata.build(), deadlineStub()::confirm)
        return value.skillId
    }

    private fun deadlineStub() = async.withDeadlineAfter(30, TimeUnit.SECONDS)

    private fun header(bundle: LocalSkillBundle) = LocalSkillImportHeader.newBuilder().setDirectoryName(bundle.directoryName)

    private suspend fun <T : Any> send(
        bundle: LocalSkillBundle,
        metadata: LocalSkillImportHeader,
        start: (StreamObserver<T>) -> StreamObserver<LocalSkillImportFrame>,
    ): T =
        withContext(Dispatchers.IO) {
            val observer = SkillUploadResponse<T>()
            val upload = start(observer)
            try {
                for (frame in skillUploadFrames(bundle, metadata)) {
                    ensureActive()
                    while (!observer.upload.isReady && !observer.result.isCompleted) {
                        observer.ready.receiveCatching()
                        ensureActive()
                    }
                    if (observer.result.isCompleted) return@withContext observer.result.await()
                    upload.onNext(frame)
                }
                if (!observer.result.isCompleted) upload.onCompleted()
                observer.result.await()
            } finally {
                if (!observer.result.isCompleted) observer.upload.cancel("The desktop skill upload was cancelled.", null)
            }
        }
}

private class SkillUploadResponse<T : Any> : ClientResponseObserver<LocalSkillImportFrame, T> {
    val result = CompletableDeferred<T>()
    val ready = SignalChannel<Unit>(SignalChannel.CONFLATED)
    lateinit var upload: ClientCallStreamObserver<LocalSkillImportFrame>
        private set
    private var received: T? = null

    override fun beforeStart(requestStream: ClientCallStreamObserver<LocalSkillImportFrame>) {
        upload = requestStream
        requestStream.setOnReadyHandler { ready.trySend(Unit) }
    }

    override fun onNext(value: T) {
        received = value
    }

    override fun onError(error: Throwable) {
        result.completeExceptionally(error)
        ready.close()
    }

    override fun onCompleted() {
        val value = received
        if (value == null) {
            result.completeExceptionally(IllegalStateException("The skill import did not return a response."))
        } else {
            result.complete(value)
        }
        ready.close()
    }
}

/** Produces bounded frames lazily so unready transports do not accumulate a second copy of the complete snapshot. */
private fun skillUploadFrames(
    bundle: LocalSkillBundle,
    metadata: LocalSkillImportHeader,
): Sequence<LocalSkillImportFrame> =
    sequence {
        yield(LocalSkillImportFrame.newBuilder().setHeader(metadata).build())
        for (entry in bundle.entries) {
            val header = LocalSkillImportEntry.newBuilder().setRelativePath(entry.path)
            val bytes = entry.bytes
            if (bytes != null) header.sizeBytes = bytes.size
            yield(LocalSkillImportFrame.newBuilder().setEntry(header).build())
            if (bytes == null) continue
            for (start in bytes.indices step LocalSkillBundleLimits.MAX_CHUNK_BYTES) {
                val size = minOf(LocalSkillBundleLimits.MAX_CHUNK_BYTES, bytes.size - start)
                yield(LocalSkillImportFrame.newBuilder().setChunk(ByteString.copyFrom(bytes, start, size)).build())
            }
        }
    }
