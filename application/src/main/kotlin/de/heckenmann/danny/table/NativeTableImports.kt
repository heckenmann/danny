/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.workspace.textContentDigest
import jakarta.annotation.PreDestroy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Component
import java.io.Closeable
import java.io.IOException
import java.nio.file.Path

/** Joins the native reader, private staging and managed create operation. */
@Component
internal class NativeTableImports(
    @Qualifier("serverDataRoot") dataRoot: Path,
    private val tables: WorkspaceTableService,
    applicationScope: CoroutineScope? = null,
) : Closeable {
    private val previews = TableImportPreviews()
    private val uploads = TableImportUploads(dataRoot, TableDocumentCodec.MAX_BYTES) { bytes -> bytes }

    private val reaper =
        applicationScope?.launch(Dispatchers.IO) {
            while (isActive) {
                delay(REAP_INTERVAL_MILLIS)
                try {
                    reapExpired()
                } catch (_: IOException) {
                    logger.warn("Could not clean up expired table imports; will retry.")
                }
            }
        }

    fun begin(
        owner: String,
        size: Long,
    ): String = uploads.begin(owner, size)

    fun append(
        owner: String,
        id: String,
        offset: Long,
        bytes: ByteArray,
    ): Long = uploads.append(owner, id, offset, bytes)

    fun abort(
        owner: String,
        id: String,
    ) = uploads.abort(owner, id)

    fun finish(
        owner: String,
        id: String,
        checksum: ByteArray?,
    ): String = previewBytes(owner, uploads.finish(owner, id, checksum)) {}

    /** Detects the container from the payload, then validates it with the format reader. */
    private fun previewBytes(
        owner: String,
        bytes: ByteArray,
        verifySource: () -> Unit,
    ): String =
        if (bytes.startsAsZip()) {
            previews.openWorkbook(owner, bytes, verifySource)
        } else {
            previews.open(owner, TableDocumentCodec.decode(bytes), verifySource)
        }

    fun selectSheet(
        owner: String,
        id: String,
        name: String,
    ): String = previews.selectSheet(owner, id, name)

    private fun ByteArray.startsAsZip(): Boolean = size >= ZIP_SIGNATURE.size && ZIP_SIGNATURE.indices.all { this[it] == ZIP_SIGNATURE[it] }

    /** Copies a managed table or workbook only while the authorized source revision still matches. */
    fun previewManaged(
        owner: String,
        id: String,
        authorizeRead: () -> Unit = {},
    ): String {
        authorizeRead()
        val source = tables.requireImportSource(id)
        return previewSource(owner) {
            authorizeRead()
            tables.readImportSource(source)
        }
    }

    /** Leases bytes from a reader that checks the same source authorization on every invocation. */
    fun previewSource(
        owner: String,
        readAuthorized: () -> ByteArray,
    ): String {
        val bytes = readAuthorized()
        val digest = textContentDigest(bytes)
        return previewBytes(owner, bytes) {
            if (textContentDigest(readAuthorized()) != digest) throw StaleWorkspaceTableException()
        }
    }

    fun inspect(
        owner: String,
        id: String,
    ): TableImportSample = previews.inspect(owner, id)

    fun confirm(
        owner: String,
        id: String,
        name: String,
    ): WorkspaceFileRecord = previews.confirm(owner, id, name, tables::create)

    fun cancel(
        owner: String,
        id: String,
    ) = previews.cancel(owner, id)

    fun reapExpired() {
        uploads.reapExpired()
        previews.reapExpired()
    }

    @PreDestroy
    override fun close() {
        reaper?.cancel()
        uploads.close()
    }

    private companion object {
        val ZIP_SIGNATURE = byteArrayOf(0x50, 0x4b, 0x03, 0x04)
        const val REAP_INTERVAL_MILLIS = 30_000L
        val logger = LoggerFactory.getLogger(NativeTableImports::class.java)
    }
}
