/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.agent.tools.ToolCallEvent
import de.heckenmann.danny.agent.tools.api.ToolResult
import de.heckenmann.danny.canvas.withCanvasService
import de.heckenmann.danny.protocol.v1.DesktopCanvasServiceGrpc
import de.heckenmann.danny.protocol.v1.DesktopCanvasValue
import io.grpc.StatusRuntimeException
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import io.mockk.mockk
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class DesktopChangeTest {
    @Test
    fun `desktop writes publish bounded metadata while reads and failed writes stay silent`() =
        withCanvasService { service, _ ->
            val changes = DesktopChangeInterceptor()
            val name = InProcessServerBuilder.generateName()
            DannyGrpcServer(
                DannyGrpcSessionService(mockk()),
                name,
                listOf(GrpcDesktopCanvasService(SpringCanvasPort(service))),
                changes,
            ).use {
                it.start()
                val channel = InProcessChannelBuilder.forName(name).directExecutor().build()
                try {
                    val stub = DesktopCanvasServiceGrpc.newBlockingStub(channel)
                    val empty = DesktopCanvasValue.getDefaultInstance()
                    stub.snapshot(empty)
                    assertFailsWith<StatusRuntimeException> { stub.drawText(empty) }
                    assertEquals("", changes.summary(null))
                    repeat(13) { stub.clear(empty) }
                    assertEquals("", changes.summary(setOf("todos")))
                    assertEquals(changes.summary(null), changes.summary(setOf("canvas")))
                    assertEquals((2..13).joinToString(", ") { "#$it Canvas.Clear" }, changes.summary(null))
                } finally {
                    channel.shutdownNow()
                }
            }
        }

    @Test
    fun `model edits notify the right area without exposing input or read calls`() {
        val event =
            ToolCallEvent(
                "canvas",
                "canvas",
                inputJson = """{"action":"drawText","text":"private"}""",
                context = emptyMap(),
                result = ToolResult("canvas", true, "", canvasVisibleChange = true),
                startedAtUtc = Instant.EPOCH,
                finishedAtUtc = Instant.EPOCH,
                durationMillis = 0,
            )
        assertEquals("Canvas", event.changedArea())
        assertNull(event.copy(result = event.result.copy(canvasVisibleChange = false)).changedArea())
        assertNull(
            event.copy(inputJson = """{"action":"setLayerName"}""", result = event.result.copy(canvasVisibleChange = false)).changedArea(),
        )
        assertNull(event.copy(inputJson = """{"action":"get"}""").changedArea())
        assertNull(event.copy(result = event.result.copy(success = false)).changedArea())
        assertEquals("Todos", event.copy(toolId = "todos", inputJson = """{"action":"add"}""").changedArea())
        assertEquals("Files", event.copy(inputJson = """{"action":"exportPng"}""").changedArea())
        assertEquals("Skills", event.copy(toolId = "skills", inputJson = """{"action":"create"}""").changedArea())
    }
}
