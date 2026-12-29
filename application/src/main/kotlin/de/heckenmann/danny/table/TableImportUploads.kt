/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.workspace.ManagedWorkspaceUploads
import java.io.Closeable
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** Parses completed local uploads privately, without assigning a workspace destination. */
internal class TableImportUploads<T>(
    dataRoot: Path,
    private val maximumBytes: Int,
    decode: (ByteArray) -> T,
) : Closeable {
    init {
        require(maximumBytes in 1 until Int.MAX_VALUE)
    }

    private val uploads =
        ManagedWorkspaceUploads(dataRoot) { _, _, partial ->
            val bytes = Files.newInputStream(partial, NOFOLLOW_LINKS).use { it.readNBytes(maximumBytes + 1) }
            require(bytes.size in 1..maximumBytes) { "Invalid table import size." }
            decode(bytes)
        }

    fun begin(
        owner: String,
        size: Long,
    ): String {
        require(size in 1L..maximumBytes.toLong()) { "Invalid table import size." }
        return uploads.begin(owner, "", "", size)
    }

    fun append(
        owner: String,
        id: String,
        offset: Long,
        bytes: ByteArray,
    ): Long = uploads.append(owner, id, offset, bytes)

    fun finish(
        owner: String,
        id: String,
        checksum: ByteArray?,
    ): T = uploads.finish(owner, id, checksum)

    fun abort(
        owner: String,
        id: String,
    ) = uploads.abort(owner, id)

    fun reapExpired() = uploads.reapExpired()

    override fun close() = uploads.close()
}
