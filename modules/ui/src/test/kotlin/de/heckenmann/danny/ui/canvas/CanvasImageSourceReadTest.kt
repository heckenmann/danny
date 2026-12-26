/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import de.heckenmann.danny.protocol.MAX_FILE_CONTENT_RANGE_BYTES
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceFileRead
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

/** Covers the managed read ticket and resource limits without multi-gigabyte fixtures. */
class CanvasImageSourceReadTest {
    @Test
    fun `reads managed image chunks and confirms EOF using the same ticket`() =
        runTest {
            val boundary = MAX_FILE_CONTENT_RANGE_BYTES
            val bytes = ByteArray(boundary + 3) { (it % 29).toByte() }
            val workspace = workspaceWithSize(bytes.size.toLong())
            every { workspace.readFileRange(TICKET, 0, boundary) } returns bytes.copyOfRange(0, boundary)
            every { workspace.readFileRange(TICKET, boundary.toLong(), 3) } returns bytes.copyOfRange(boundary, bytes.size)
            every { workspace.readFileRange(TICKET, bytes.size.toLong(), 1) } returns byteArrayOf()

            assertContentEquals(bytes, workspace.readCanvasImageSource(RECORD))

            verify(exactly = 3) { workspace.readFileRange(TICKET, any(), any()) }
            verify(exactly = 1) { workspace.closeFileRead(TICKET) }
            verify(exactly = 0) { workspace.readBytes(any()) }
        }

    @Test
    fun `rejects a logical multi-gigabyte preview before requesting content`() =
        runTest {
            val workspace = workspaceWithSize(Int.MAX_VALUE.toLong() + 1)

            assertFailsWith<IllegalArgumentException> { workspace.readCanvasImageSource(RECORD) }

            verify(exactly = 0) { workspace.readFileRange(any(), any(), any()) }
            verify(exactly = 1) { workspace.closeFileRead(TICKET) }
        }

    @Test
    fun `does not return an image if the source has unexpected extra bytes`() =
        runTest {
            val workspace = workspaceWithSize(2)
            every { workspace.readFileRange(TICKET, 0, 2) } returns byteArrayOf(1, 2)
            every { workspace.readFileRange(TICKET, 2, 1) } returns byteArrayOf(3)

            assertFailsWith<IllegalStateException> { workspace.readCanvasImageSource(RECORD) }

            verify(exactly = 1) { workspace.closeFileRead(TICKET) }
        }

    @Test
    fun `cancellation after a chunk closes the ticket without another read`() =
        runTest {
            val boundary = MAX_FILE_CONTENT_RANGE_BYTES
            val workspace = workspaceWithSize(boundary.toLong() + 1)
            val read =
                async {
                    val context = currentCoroutineContext()
                    every { workspace.readFileRange(TICKET, 0, boundary) } answers {
                        context.cancel()
                        ByteArray(boundary)
                    }
                    workspace.readCanvasImageSource(RECORD)
                }

            assertFailsWith<CancellationException> { read.await() }

            verify(exactly = 1) { workspace.readFileRange(TICKET, any(), any()) }
            verify(exactly = 1) { workspace.closeFileRead(TICKET) }
        }

    private fun workspaceWithSize(size: Long): WorkspaceFilePort =
        mockk<WorkspaceFilePort>().also { workspace ->
            every { workspace.openFileRead(RECORD) } returns WorkspaceFileRead(TICKET, size)
            every { workspace.closeFileRead(TICKET) } returns Unit
        }

    private companion object {
        const val RECORD = "managed-image"
        const val TICKET = "read-ticket"
    }
}
