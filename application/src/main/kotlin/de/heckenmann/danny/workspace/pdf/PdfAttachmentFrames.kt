/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/** Wire limits for a single list or read request to the disposable PDF attachment worker. */
internal object PdfAttachmentFrames {
    const val VERSION = 0x44504101
    const val LIST = 1
    const val READ_SELECTED = 2
    const val MAX_ENTRIES = 128
    const val MAX_NAME_CHARS = 180
    const val MAX_LIST_FRAME_BYTES = Int.SIZE_BYTES + Short.SIZE_BYTES + MAX_ENTRIES * (4 + 3 * MAX_NAME_CHARS)
    const val MAX_BODY_FRAME_BYTES = 2 * Int.SIZE_BYTES + PdfAttachmentCatalog.MAX_ATTACHMENT_BYTES

    /** Encodes only the requested operation and a local, zero-based selection index. */
    fun request(index: Int? = null): ByteArray {
        require(index == null || index in 0 until MAX_ENTRIES) { "Invalid PDF attachment selection" }
        val bytes = ByteArrayOutputStream(Int.SIZE_BYTES + 2)
        DataOutputStream(bytes).use { output ->
            output.writeInt(VERSION)
            output.writeByte(if (index == null) LIST else READ_SELECTED)
            if (index != null) output.writeByte(index)
        }
        return bytes.toByteArray()
    }

    /** Decodes a reply from an untrusted child without allocating from unchecked lengths. */
    fun decodeList(frame: ByteArray): List<PdfAttachmentInfo> {
        if (frame.size > MAX_LIST_FRAME_BYTES) throw IOException("The PDF attachment list is too large")
        return decode(frame) { input ->
            val count = input.readUnsignedShort()
            if (count > MAX_ENTRIES) throw IOException("The PDF attachment list is too large")
            List(count) { expected ->
                val index = input.readUnsignedByte()
                val name = input.readUTF()
                val readable = input.readUnsignedByte()
                if (index != expected || name.isBlank() || name.length > MAX_NAME_CHARS || readable !in 0..1) {
                    throw IOException("Invalid PDF attachment metadata")
                }
                PdfAttachmentInfo(index, name, readable == 1)
            }
        }
    }

    /** Returns the one requested attachment as opaque bytes; never interprets the payload. */
    fun decodeBody(frame: ByteArray): ByteArray {
        if (frame.size > MAX_BODY_FRAME_BYTES) throw IOException("The PDF attachment is too large")
        return decode(frame) { input ->
            val size = input.readInt()
            if (size !in 0..PdfAttachmentCatalog.MAX_ATTACHMENT_BYTES || size != input.available()) {
                throw IOException("Invalid PDF attachment body length")
            }
            ByteArray(size).also(input::readFully)
        }
    }

    private fun <T> decode(
        frame: ByteArray,
        read: (DataInputStream) -> T,
    ): T =
        DataInputStream(frame.inputStream()).use { input ->
            if (input.readInt() != VERSION) throw IOException("Unknown attachment worker version")
            read(input).also {
                if (input.read() != -1) throw IOException("Trailing PDF attachment response")
            }
        }
}
