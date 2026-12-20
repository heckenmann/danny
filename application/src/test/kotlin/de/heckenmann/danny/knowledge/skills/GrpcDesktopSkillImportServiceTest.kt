/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import com.google.protobuf.ByteString
import de.heckenmann.danny.protocol.v1.DesktopSkillImportServiceGrpc
import de.heckenmann.danny.protocol.v1.LocalSkillImportEntry
import de.heckenmann.danny.protocol.v1.LocalSkillImportFrame
import de.heckenmann.danny.protocol.v1.LocalSkillImportHeader
import de.heckenmann.danny.protocol.v1.LocalSkillImportPreview
import de.heckenmann.danny.protocol.v1.LocalSkillImportResult
import de.heckenmann.danny.server.GrpcDesktopSkillImportService
import io.grpc.Status
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import io.grpc.stub.StreamObserver
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** Verifies preview and confirmation through the in-process desktop transport. */
class GrpcDesktopSkillImportServiceTest {
    @TempDir
    lateinit var serverDataRoot: Path

    @Test
    fun `desktop RPC previews without writes and confirms only an intact matching stream`() =
        withImportedSkillCatalog(serverDataRoot) { _, _, store, imports ->
            val name = InProcessServerBuilder.generateName()
            val server =
                InProcessServerBuilder
                    .forName(name)
                    .directExecutor()
                    .addService(GrpcDesktopSkillImportService(imports))
                    .build()
                    .start()
            val channel = InProcessChannelBuilder.forName(name).directExecutor().build()
            try {
                val stub = DesktopSkillImportServiceGrpc.newStub(channel)
                val bytes = manifest("Example")
                val preview = CompletableFuture<LocalSkillImportPreview>()
                sendSnapshot(stub.preview(completingObserver(preview)), bytes)
                val fingerprint = preview.get(5, TimeUnit.SECONDS).fingerprint
                assertFalse(Files.exists(serverDataRoot.resolve("workspace")))

                val mismatch = CompletableFuture<LocalSkillImportResult>()
                val altered = manifest("Altered")
                sendSnapshot(stub.confirm(completingObserver(mismatch)), altered, fingerprint)
                val error = assertFailsWith<ExecutionException> { mismatch.get(5, TimeUnit.SECONDS) }
                assertEquals(Status.Code.INVALID_ARGUMENT, Status.fromThrowable(error.cause).code)
                assertFalse(Files.exists(serverDataRoot.resolve("workspace")))

                val confirmed = CompletableFuture<LocalSkillImportResult>()
                sendSnapshot(stub.confirm(completingObserver(confirmed)), bytes, fingerprint)
                val id = confirmed.get(5, TimeUnit.SECONDS).skillId
                assertEquals(1L, store.getSkill(id)?.revision)
            } finally {
                channel.shutdownNow()
                server.shutdownNow()
            }
        }

    private fun sendSnapshot(
        request: StreamObserver<LocalSkillImportFrame>,
        bytes: ByteArray,
        fingerprint: String? = null,
    ) {
        val header =
            LocalSkillImportHeader.newBuilder().setDirectoryName("sample").apply {
                if (fingerprint != null) setPreviewFingerprint(fingerprint)
            }
        request.onNext(LocalSkillImportFrame.newBuilder().setHeader(header).build())
        val entry = LocalSkillImportEntry.newBuilder().setRelativePath("SKILL.md").setSizeBytes(bytes.size)
        request.onNext(LocalSkillImportFrame.newBuilder().setEntry(entry).build())
        request.onNext(LocalSkillImportFrame.newBuilder().setChunk(ByteString.copyFrom(bytes)).build())
        request.onCompleted()
    }

    private fun <T> completingObserver(result: CompletableFuture<T>): StreamObserver<T> =
        object : StreamObserver<T> {
            override fun onNext(value: T) {
                result.complete(value)
            }

            override fun onError(error: Throwable) {
                result.completeExceptionally(error)
            }

            override fun onCompleted() = Unit
        }

    private fun manifest(description: String): ByteArray =
        "---\nname: sample\ndescription: $description\n---\n$description instructions".encodeToByteArray()
}
