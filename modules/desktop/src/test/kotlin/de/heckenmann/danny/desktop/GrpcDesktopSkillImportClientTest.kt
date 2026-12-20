/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import de.heckenmann.danny.protocol.LocalSkillBundle
import de.heckenmann.danny.protocol.LocalSkillBundleEntry
import de.heckenmann.danny.protocol.LocalSkillBundleLimits
import de.heckenmann.danny.protocol.LocalSkillReplacement
import de.heckenmann.danny.protocol.v1.DesktopSkillImportServiceGrpc
import de.heckenmann.danny.protocol.v1.LocalSkillImportFrame
import de.heckenmann.danny.protocol.v1.LocalSkillImportPreview
import de.heckenmann.danny.protocol.v1.LocalSkillImportResult
import io.grpc.Status
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import io.grpc.stub.StreamObserver
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

class GrpcDesktopSkillImportClientTest {
    @Test
    fun `preview and confirm preserve bytes and distinguish empty directories from files`() {
        val service = RecordingSkillService()
        withClient(service) { client ->
            val bytes = ByteArray(LocalSkillBundleLimits.MAX_CHUNK_BYTES * 2 + 19) { it.toByte() }
            val bundle =
                LocalSkillBundle(
                    "sample",
                    listOf(
                        LocalSkillBundleEntry("empty-dir", null),
                        LocalSkillBundleEntry("empty", ByteArray(0)),
                        LocalSkillBundleEntry("SKILL.md", bytes),
                    ),
                )
            val preview = runBlocking { client.preview(bundle) }
            val result = runBlocking { client.confirm(bundle, preview.fingerprint, LocalSkillReplacement("stable", 7)) }
            assertEquals("stable", result)
            assertEquals("sample", preview.name)
            val (previewFrames, confirmFrames) = service.uploads
            assertEquals(previewFrames.drop(1), confirmFrames.drop(1))
            assertFalse(previewFrames.first().header.hasPreviewFingerprint())
            assertFalse(previewFrames[1].entry.hasSizeBytes())
            assertTrue(previewFrames[2].entry.hasSizeBytes())
            assertEquals(0, previewFrames[2].entry.sizeBytes)
            assertEquals("preview-fingerprint", confirmFrames.first().header.previewFingerprint)
            assertEquals(
                7L,
                confirmFrames
                    .first()
                    .header.replacement.expectedRevision,
            )
            val chunks = confirmFrames.drop(4).map { it.chunk.toByteArray() }
            assertEquals(listOf(65536, 65536, 19), chunks.map(ByteArray::size))
            assertArrayEquals(bytes, chunks.reduce(ByteArray::plus))
        }
    }

    @Test
    fun `server rejection is returned without hanging on upload readiness`() {
        val reject =
            object : DesktopSkillImportServiceGrpc.DesktopSkillImportServiceImplBase() {
                override fun preview(observer: StreamObserver<LocalSkillImportPreview>): StreamObserver<LocalSkillImportFrame> {
                    observer.onError(Status.INVALID_ARGUMENT.withDescription("Rejected.").asRuntimeException())
                    return receiver { }
                }
            }
        withClient(reject) { client ->
            val failure = runCatching { runBlocking { client.preview(LocalSkillBundle("sample", emptyList())) } }.exceptionOrNull()
            assertEquals(Status.Code.INVALID_ARGUMENT, Status.fromThrowable(failure).code)
        }
    }

    private fun withClient(
        service: DesktopSkillImportServiceGrpc.DesktopSkillImportServiceImplBase,
        run: (GrpcDesktopSkillImportClient) -> Unit,
    ) {
        val name = InProcessServerBuilder.generateName()
        val server =
            InProcessServerBuilder
                .forName(name)
                .directExecutor()
                .addService(service)
                .build()
                .start()
        val channel = InProcessChannelBuilder.forName(name).directExecutor().build()
        try {
            run(GrpcDesktopSkillImportClient(channel))
        } finally {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS)
            server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS)
        }
    }

    private class RecordingSkillService : DesktopSkillImportServiceGrpc.DesktopSkillImportServiceImplBase() {
        val uploads = mutableListOf<List<LocalSkillImportFrame>>()

        override fun preview(observer: StreamObserver<LocalSkillImportPreview>): StreamObserver<LocalSkillImportFrame> =
            receiver {
                uploads.add(it)
                observer.onNext(
                    LocalSkillImportPreview
                        .newBuilder()
                        .setName("sample")
                        .setFingerprint("preview-fingerprint")
                        .build(),
                )
                observer.onCompleted()
            }

        override fun confirm(observer: StreamObserver<LocalSkillImportResult>): StreamObserver<LocalSkillImportFrame> =
            receiver {
                uploads.add(it)
                observer.onNext(LocalSkillImportResult.newBuilder().setSkillId("stable").build())
                observer.onCompleted()
            }
    }
}

private fun receiver(complete: (List<LocalSkillImportFrame>) -> Unit): StreamObserver<LocalSkillImportFrame> =
    object : StreamObserver<LocalSkillImportFrame> {
        private val frames = mutableListOf<LocalSkillImportFrame>()

        override fun onNext(value: LocalSkillImportFrame) {
            frames.add(value)
        }

        override fun onError(error: Throwable) = Unit

        override fun onCompleted() = complete(frames.toList())
    }
