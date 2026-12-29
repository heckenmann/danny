/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipFile
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.ZipEntry

/** Checks entry structure and real decompressed size before the spreadsheet library sees the archive. */
internal object OdsZipContents {
    private const val MAX_ENTRY_BYTES = 16L * 1024 * 1024
    private const val MAX_INFLATED_BYTES = 32L * 1024 * 1024
    private const val MAX_NAME_BYTES = 1024
    private const val INVALID_ENTRY = "Invalid or unsupported spreadsheet archive entry."
    private const val SIZE_LIMIT = "Spreadsheet archive contents exceed the size limit."

    fun verify(
        bytes: ByteArray,
        maxEntryBytes: Long = MAX_ENTRY_BYTES,
        maxTotalBytes: Long = MAX_INFLATED_BYTES,
        captureLimits: Map<String, Long> = emptyMap(),
        requiredFiles: Set<String> = emptySet(),
        inspectEntry: (String) -> Unit = {},
    ): Map<String, ByteArray> {
        val count = OdsZipEnvelope.entryCount(bytes)
        val required = requiredFiles.toMutableSet()
        val captured = mutableMapOf<String, ByteArray>()
        try {
            ZipFile
                .builder()
                .setSeekableByteChannel(SeekableInMemoryByteChannel(bytes))
                .setUseUnicodeExtraFields(false)
                .get()
                .use { zip ->
                    val names = HashSet<String>(count)
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    for (entry in zip.entries.asSequence()) {
                        require(names.size < count && names.add(checkedName(entry))) { INVALID_ENTRY }
                        require(zip.canReadEntryData(entry) && isSupported(entry)) { INVALID_ENTRY }
                        inspectEntry(entry.name)
                        if (!entry.isDirectory) required.remove(entry.name)
                        val captureLimit = captureLimits[entry.name]
                        val limit = minOf(maxEntryBytes, maxTotalBytes - total, captureLimit ?: maxEntryBytes)
                        require(entry.size in 0..limit) { SIZE_LIMIT }
                        val output = captureLimit?.let { ByteArrayOutputStream() }
                        total += verifyEntry(zip, entry, buffer, limit, output)
                        if (output != null) captured[entry.name] = output.toByteArray()
                    }
                    require(names.size == count && required.isEmpty()) { INVALID_ENTRY }
                }
        } catch (_: IOException) {
            // Do not surface ZIP member names, payloads, or parser diagnostics.
            throw IllegalArgumentException(INVALID_ENTRY)
        }
        return captured
    }

    private fun checkedName(entry: ZipArchiveEntry): String {
        val name = entry.name
        val normalized = name.removeSuffix("/")
        require(
            name.toByteArray(Charsets.UTF_8).size in 1..MAX_NAME_BYTES &&
                '\\' !in name &&
                ':' !in name &&
                name.none { it.isISOControl() || it == '\uFFFD' } &&
                normalized.split('/').none { it.isEmpty() || it == "." || it == ".." },
        ) { INVALID_ENTRY }
        return normalized
    }

    private fun isSupported(entry: ZipArchiveEntry): Boolean =
        !entry.isUnixSymlink &&
            !entry.generalPurposeBit.usesEncryption() &&
            (!entry.isDirectory || entry.size == 0L) &&
            (entry.method == ZipEntry.STORED || entry.method == ZipEntry.DEFLATED)

    private fun verifyEntry(
        zip: ZipFile,
        entry: ZipArchiveEntry,
        buffer: ByteArray,
        limit: Long,
        output: ByteArrayOutputStream?,
    ): Long {
        val crc = CRC32()
        var bytesRead = 0L
        zip.getInputStream(entry).use { input ->
            while (true) {
                val size = input.read(buffer)
                if (size == -1) break
                bytesRead += size
                require(bytesRead <= limit) { SIZE_LIMIT }
                crc.update(buffer, 0, size)
                output?.write(buffer, 0, size)
            }
        }
        require(entry.size == bytesRead && entry.crc == crc.value) { INVALID_ENTRY }
        return bytesRead
    }
}
