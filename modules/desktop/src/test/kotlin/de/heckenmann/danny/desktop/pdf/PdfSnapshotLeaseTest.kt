/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import de.heckenmann.danny.protocol.MAX_FILE_CONTENT_RANGE_BYTES
import de.heckenmann.danny.protocol.PdfPageSize
import de.heckenmann.danny.protocol.PdfTileRequest
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceFileRead
import java.io.IOException
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** Verifies stable-ID staging, bounded reads, and cleanup when the revision cannot be copied. */
class PdfSnapshotLeaseTest {
    @Test
    fun `each range comes from a single ticket and cleanup removes the private copy`() {
        withRoot { root ->
            val bytes = ByteArray(MAX_FILE_CONTENT_RANGE_BYTES + 19) { it.toByte() }
            val source =
                Source(bytes.size.toLong()) { offset, limit ->
                    bytes.copyOfRange(offset.toInt(), offset.toInt() + limit)
                }
            val lease = PdfSnapshotLease.stage(source.port, "persistent-file-id", root)
            lease.use {
                assertEquals(1, source.closed)
                assertEquals(listOf(0L, MAX_FILE_CONTENT_RANGE_BYTES.toLong()), source.offsets)
                assertContentEquals(bytes, Files.readAllBytes(it.workerInput))
            }
            assertFalse(Files.exists(lease.workerInput))
        }
    }

    @Test
    fun `oversize and premature end close the ticket without leaving a partial file`() {
        withRoot { root ->
            val huge = Source(Long.MAX_VALUE) { _, _ -> error("Must check size before reading") }
            val empty = Source(32) { _, _ -> byteArrayOf() }
            val overRead = Source(1) { _, _ -> ByteArray(2) }
            for (source in listOf(huge, empty, overRead)) {
                assertFailsWith<IOException> { PdfSnapshotLease.stage(source.port, "persistent-file-id", root) }
                assertEquals(1, source.closed)
            }
        }
    }

    @Test
    fun `a changed source after the first range leaves no file for the renderer`() {
        withRoot { root ->
            val source =
                Source(1024) { offset, _ ->
                    if (offset > 0) error("Fixture revision changed")
                    ByteArray(10)
                }
            val error = assertFailsWith<IllegalStateException> { PdfSnapshotLease.stage(source.port, "persistent-file-id", root) }
            assertEquals("Fixture revision changed", error.message)
            assertEquals(listOf(0L, 10L), source.offsets)
            assertEquals(1, source.closed)
        }
    }

    @Test
    fun `closing a session terminates its current worker before releasing the file`() {
        withRoot { root ->
            val source = Source(32) { _, limit -> ByteArray(limit) }
            val snapshot = PdfSnapshotLease.stage(source.port, "persistent-file-id", root)
            val expectedSnapshot = snapshot
            val started = CompletableFuture<Process>()
            val releasedSnapshot = CompletableFuture<Path>()
            val session =
                PdfWorkerSession(
                    snapshot,
                    object : PdfWorkerLauncher {
                        override fun start(snapshot: Path): Process {
                            assertEquals(expectedSnapshot.workerInput, snapshot)
                            return startPdfFixture("hang").also { started.complete(it) }
                        }

                        override fun close(snapshot: Path) {
                            releasedSnapshot.complete(snapshot)
                        }
                    },
                )
            val request = PdfTileRequest(0, 4, 3, 0, 0, 8, 8)
            val attempt = FutureTask { runCatching { session.render(request, 30_000) } }
            Thread.ofVirtual().start(attempt)
            try {
                val child = started.get(5, TimeUnit.SECONDS)
                assertFailsWith<IllegalStateException> { session.render(request, 5_000) }
                session.close()
                session.released.toCompletableFuture().get(5, TimeUnit.SECONDS)
                assertEquals(snapshot.workerInput, releasedSnapshot.get(5, TimeUnit.SECONDS))
                assertFalse(child.isAlive)
                assertFalse(Files.exists(snapshot.workerInput))
                assertEquals(true, attempt.get(5, TimeUnit.SECONDS).isFailure)
                assertFailsWith<IllegalStateException> { session.metadata(5_000) }
            } finally {
                session.close()
                session.released.toCompletableFuture().get(5, TimeUnit.SECONDS)
            }
        }
    }

    @Test
    fun `managed viewer caches a page tile and rejects requests after closing`() {
        withRoot { root ->
            val source = Source(32) { _, limit -> ByteArray(limit) }
            val starts = mutableListOf<Path>()
            val document =
                PdfManagedDocument.open(source.port, "persistent-file-id", root) { path ->
                    starts.add(path)
                    startPdfFixture(if (starts.size == 1) "metadata" else "ok")
                }
            val tile = PdfTileRequest(0, 4, 3, 0, 0, 8, 8)
            document.use {
                assertEquals(listOf(PdfPageSize(120f, 80f)), it.pages)
                // Mutation by the consumer must not change the cached copy.
                it.render(tile)[0] = 9
                assertContentEquals(ByteArray(tile.byteCount) { 37 }, it.render(tile))
                assertFailsWith<IllegalArgumentException> { it.render(tile.copy(pageIndex = 1)) }
                assertEquals(2, starts.size)
                assertEquals(1, starts.distinct().size)
            }
            assertFalse(Files.exists(starts.first()))
            assertFailsWith<IllegalStateException> { document.render(tile) }
        }
    }

    private fun withRoot(action: (Path) -> Unit) {
        val root = Files.createTempDirectory("danny-pdf-lease-test-")
        try {
            action(root)
        } finally {
            // Nonempty deletion fails the test, so leaked stage files are visible as failures.
            Files.delete(root)
        }
    }

    private class Source(
        length: Long,
        read: (Long, Int) -> ByteArray,
    ) {
        var closed = 0
            private set
        val offsets = mutableListOf<Long>()

        val port: WorkspaceFilePort =
            Proxy.newProxyInstance(WorkspaceFilePort::class.java.classLoader, arrayOf(WorkspaceFilePort::class.java)) { _, method, args ->
                when (method.name) {
                    "openFileRead" -> {
                        assertEquals("persistent-file-id", args.single())
                        WorkspaceFileRead("ticket", length)
                    }
                    "readFileRange" -> {
                        assertEquals("ticket", args[0])
                        val offset = args[1] as Long
                        offsets += offset
                        read(offset, args[2] as Int)
                    }
                    "closeFileRead" -> {
                        assertEquals("ticket", args.single())
                        closed++
                        Unit
                    }
                    else -> error("Unexpected workspace file operation")
                }
            } as WorkspaceFilePort
    }
}
