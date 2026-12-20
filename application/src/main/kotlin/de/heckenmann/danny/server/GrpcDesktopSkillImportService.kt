/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.knowledge.skills.AgentSkillImportReplacement
import de.heckenmann.danny.knowledge.skills.AgentSkillImportService
import de.heckenmann.danny.knowledge.skills.LocalSkillBundleTransfer
import de.heckenmann.danny.knowledge.skills.ValidatedAgentSkillBundle
import de.heckenmann.danny.protocol.LocalSkillBundleLimits
import de.heckenmann.danny.protocol.v1.DesktopSkillImportServiceGrpc
import de.heckenmann.danny.protocol.v1.LocalSkillImportFrame
import de.heckenmann.danny.protocol.v1.LocalSkillImportHeader
import de.heckenmann.danny.protocol.v1.LocalSkillImportPreview
import de.heckenmann.danny.protocol.v1.LocalSkillImportReplacement
import de.heckenmann.danny.protocol.v1.LocalSkillImportResult
import io.grpc.Status
import io.grpc.stub.ServerCallStreamObserver
import io.grpc.stub.StreamObserver
import org.springframework.stereotype.Component
import reactor.core.Disposable
import reactor.core.publisher.Mono
import reactor.core.scheduler.Schedulers
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/** Accepts bounded local snapshots only over the same-process desktop connection. */
@Component
internal class GrpcDesktopSkillImportService(
    private val skills: AgentSkillImportService,
) : DesktopSkillImportServiceGrpc.DesktopSkillImportServiceImplBase(),
    DesktopOnlyGrpcService {
    override fun preview(responseObserver: StreamObserver<LocalSkillImportPreview>): StreamObserver<LocalSkillImportFrame> =
        SkillImportStream(responseObserver, confirm = false) { _, bundle, _ ->
            val summary = skills.previewTransfer(bundle)
            LocalSkillImportPreview
                .newBuilder()
                .setName(summary.metadata.name)
                .setDescription(summary.metadata.description)
                .setFingerprint(summary.fingerprint)
                .setEntryCount(bundle.entries.size)
                .setTotalBytes(bundle.entries.sumOf { it.bytes?.size ?: 0 })
                .apply {
                    summary.existingImport?.let {
                        setExistingImport(
                            LocalSkillImportReplacement.newBuilder().setSkillId(it.skillId).setExpectedRevision(it.expectedRevision),
                        )
                    }
                }.build()
        }

    override fun confirm(responseObserver: StreamObserver<LocalSkillImportResult>): StreamObserver<LocalSkillImportFrame> =
        SkillImportStream(responseObserver, confirm = true) { header, bundle, isCancelled ->
            val replacement =
                if (header.hasReplacement()) {
                    AgentSkillImportReplacement(header.replacement.skillId, header.replacement.expectedRevision)
                } else {
                    null
                }
            val id = skills.confirmTransfer(bundle, header.previewFingerprint, replacement, isCancelled)
            LocalSkillImportResult.newBuilder().setSkillId(id).build()
        }
}

private class SkillImportStream<T : Any>(
    private val response: StreamObserver<T>,
    private val confirm: Boolean,
    private val complete: (LocalSkillImportHeader, ValidatedAgentSkillBundle, () -> Boolean) -> T,
) : StreamObserver<LocalSkillImportFrame> {
    private val server = response as? ServerCallStreamObserver<T>
    private val processing = AtomicReference<Disposable?>()
    private var header: LocalSkillImportHeader? = null
    private var transfer: LocalSkillBundleTransfer? = null
    private var ended = false

    init {
        server?.setOnCancelHandler { processing.get()?.dispose() }
    }

    override fun onNext(value: LocalSkillImportFrame) {
        if (ended || cancelled()) return
        try {
            when (value.partCase) {
                LocalSkillImportFrame.PartCase.HEADER -> start(value.header)
                LocalSkillImportFrame.PartCase.ENTRY -> {
                    val entry = value.entry
                    collector().startEntry(entry.relativePath, if (entry.hasSizeBytes()) entry.sizeBytes else null)
                }
                LocalSkillImportFrame.PartCase.CHUNK -> {
                    require(value.chunk.size() in 1..LocalSkillBundleLimits.MAX_CHUNK_BYTES) { "Invalid skill stream chunk size." }
                    collector().append(value.chunk.toByteArray())
                }
                else -> throw IllegalArgumentException("Invalid skill stream frame.")
            }
        } catch (error: IllegalArgumentException) {
            ended = true
            response.onError(invalid(error))
        }
    }

    override fun onError(error: Throwable) {
        ended = true
        processing.get()?.dispose()
    }

    override fun onCompleted() {
        if (ended || cancelled()) return
        ended = true
        val work =
            Mono
                .fromCallable {
                    val completedHeader = requireNotNull(header) { "A skill stream must start with a header." }
                    val bundle = collector().finish()
                    if (cancelled()) throw InterruptedException()
                    complete(completedHeader, bundle, ::cancelled)
                }.subscribeOn(Schedulers.boundedElastic())
                .subscribe(
                    {
                        if (!cancelled()) {
                            response.onNext(it)
                            response.onCompleted()
                        }
                    },
                    { error ->
                        if (!cancelled()) {
                            response.onError(
                                when (error) {
                                    is IllegalArgumentException -> invalid(error)
                                    is InterruptedException -> Status.CANCELLED.asRuntimeException()
                                    else -> Status.INTERNAL.withDescription("The skill operation failed.").asRuntimeException()
                                },
                            )
                        }
                    },
                )
        processing.set(work)
        if (cancelled()) work.dispose()
    }

    private fun start(value: LocalSkillImportHeader) {
        require(header == null) { "A skill stream must contain exactly one header." }
        require(value.directoryName.length in 1..64 && SKILL_DIRECTORY.matches(value.directoryName)) { "Invalid skill directory name." }
        if (confirm) {
            require(value.hasPreviewFingerprint() && FINGERPRINT.matches(value.previewFingerprint)) { "Invalid preview fingerprint." }
            if (value.hasReplacement()) {
                val id = value.replacement.skillId
                require(runCatching { UUID.fromString(id).toString() }.getOrNull() == id && value.replacement.expectedRevision > 0) {
                    "Invalid skill replacement target."
                }
            }
        } else {
            require(!value.hasPreviewFingerprint() && !value.hasReplacement()) { "Preview cannot include confirmation fields." }
        }
        header = value
        transfer = LocalSkillBundleTransfer(value.directoryName)
    }

    private fun collector() = requireNotNull(transfer) { "A skill stream must start with a header." }

    private fun cancelled(): Boolean = server?.isCancelled == true

    private fun invalid(error: IllegalArgumentException) = Status.INVALID_ARGUMENT.withDescription(error.message).asRuntimeException()
}

private val SKILL_DIRECTORY = Regex("[a-z0-9]+(?:-[a-z0-9]+)*")
private val FINGERPRINT = Regex("[0-9a-f]{64}")
