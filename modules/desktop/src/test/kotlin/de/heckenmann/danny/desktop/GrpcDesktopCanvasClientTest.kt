/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import de.heckenmann.danny.protocol.CanvasEdit
import de.heckenmann.danny.protocol.CanvasFigureTransform
import de.heckenmann.danny.protocol.CanvasImageSnapshot
import de.heckenmann.danny.protocol.CanvasPoint
import de.heckenmann.danny.protocol.CanvasPort
import de.heckenmann.danny.protocol.CanvasSnapshot
import de.heckenmann.danny.server.DannyGrpcServer
import de.heckenmann.danny.server.DannyGrpcSessionService
import de.heckenmann.danny.server.GrpcDesktopCanvasService
import io.grpc.StatusRuntimeException
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Checks canvas arguments and binary capture across the same-process boundary. */
class GrpcDesktopCanvasClientTest {
    @Test
    fun `canvas commands and image bytes do not use any direct bridge`() =
        runBlocking {
            val canvas = mockk<CanvasPort>()
            val snapshot = CanvasSnapshot(0, 100, true, figures = emptyList())
            val view =
                de.heckenmann.danny.protocol
                    .CanvasViewState(1, 2, 1.25f, 4f, 5f, false, "PAN")
            every { canvas.reportView(view) } returns true
            val edit =
                CanvasEdit(
                    revision = 7,
                    selection = setOf(0, 2),
                    transforms =
                        listOf(
                            CanvasFigureTransform(index = 2, x = 4.0, y = 5.0, width = 30.0, height = 40.0, figureId = "figure-2"),
                        ),
                    deleteSelection = true,
                    documentId = "document-1",
                    selectionIds = setOf("figure-1", "figure-2"),
                )
            val points = listOf(CanvasPoint(1.0, 2.0), CanvasPoint(4.0, 7.0))
            val image = CanvasImageSnapshot("png", "image/png", byteArrayOf(0, 42, -1), 100, 50)
            every { canvas.snapshot() } returns snapshot
            every { canvas.drawStroke(points, "black", 2.5, 6L) } returns snapshot
            every { canvas.openDocument(null, "figure.canvas") } returns snapshot
            every { canvas.applyEdit(edit) } returns snapshot.copy(revision = 8)
            every { canvas.captureImage("png") } returns image

            DannyGrpcServer(
                sessionService = DannyGrpcSessionService(mockk()),
                inProcessName = UUID.randomUUID().toString(),
                desktopServices =
                    listOf(
                        GrpcDesktopCanvasService(canvas),
                    ),
            ).use { server ->
                server.start()
                val ui =
                    LocalApplicationConnection(server.inProcessServerName()).use {
                        it.awaitReady()
                        val port = it.application.canvas
                        assertEquals(snapshot, port.snapshot())
                        assertEquals(true, port.reportView(view))
                        assertEquals(snapshot, port.drawStroke(points, "black", 2.5, 6L))
                        assertEquals(snapshot, port.openDocument(null, "figure.canvas"))
                        assertEquals(snapshot.copy(revision = 8), port.applyEdit(edit))
                        val received = port.captureImage("png")
                        assertContentEquals(image.bytes, received.bytes)
                        assertEquals(image.format, received.format)
                        assertEquals(image.width, received.width)
                        port
                    }
                assertFailsWith<StatusRuntimeException> { ui.captureImage("png") }
                verify(exactly = 1) { canvas.captureImage("png") }
            }
        }
}
