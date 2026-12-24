/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.MAX_WORKSPACE_UPLOAD_CHUNK_BYTES
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Checks picker upload bytes, bounded chunks, and abort on cancellation or file mutation. */
class WorkspaceSelectedFileUploadTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `selected file is copied in bounded chunks with checksum and no host path`() {
        val content = ByteArray(MAX_WORKSPACE_UPLOAD_CHUNK_BYTES + 31) { it.toByte() }
        val source = Files.write(root.resolve("sample.dat"), content)
        val output = ByteArrayOutputStream()
        val progress = mutableListOf<Long>()
        val record = WorkspaceFile("id", "imports/sample.dat", "sample.dat", "application/octet-stream", content.size.toLong(), "", "", "")
        val port =
            recordingPort { method, args ->
                when (method) {
                    "beginFileUpload" -> {
                        assertEquals(listOf("imports", "sample.dat", content.size.toLong()), args.toList())
                        "session"
                    }
                    "appendFileUpload" -> {
                        assertEquals("session", args[0])
                        assertEquals(output.size().toLong(), args[1])
                        val chunk = args[2] as ByteArray
                        assertTrue(chunk.size in 1..MAX_WORKSPACE_UPLOAD_CHUNK_BYTES)
                        output.write(chunk)
                        output.size().toLong()
                    }
                    "finishFileUpload" -> {
                        assertContentEquals(MessageDigest.getInstance("SHA-256").digest(content), args[1] as ByteArray)
                        record
                    }
                    else -> error("Unexpected call: $method")
                }
            }
        assertEquals(record, port.uploadSelectedWorkspaceFile("imports", source, {}) { sent, _ -> progress += sent })
        assertContentEquals(content, output.toByteArray())
        assertEquals(listOf(0L, content.size.toLong()), progress)
    }

    @Test
    fun `cancelled or changed selection aborts instead of publishing`() {
        val source = Files.write(root.resolve("sample.dat"), byteArrayOf(21))
        var sent = false
        var aborts = 0
        val port =
            recordingPort { method, _ ->
                when (method) {
                    "beginFileUpload" -> "session"
                    "appendFileUpload" -> {
                        Files.write(source, byteArrayOf(31, 32))
                        sent = true
                        1L
                    }
                    "abortFileUpload" -> {
                        aborts++
                        null
                    }
                    else -> error("Unexpected call: $method")
                }
            }
        assertFailsWith<CancellationException> {
            port.uploadSelectedWorkspaceFile("imports", source, { if (sent) throw CancellationException() }) { _, _ -> }
        }
        Files.write(source, byteArrayOf(21))
        assertFailsWith<IOException> { port.uploadSelectedWorkspaceFile("imports", source, {}) { _, _ -> } }
        assertEquals(2, aborts)
    }

    private fun recordingPort(call: (String, Array<Any?>) -> Any?): WorkspaceFilePort =
        Proxy.newProxyInstance(WorkspaceFilePort::class.java.classLoader, arrayOf(WorkspaceFilePort::class.java)) { _, method, args ->
            call(method.name, args ?: emptyArray())
        } as WorkspaceFilePort
}
