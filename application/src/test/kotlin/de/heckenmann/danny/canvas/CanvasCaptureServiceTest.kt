/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.error.CanvasOperationException
import de.heckenmann.danny.image.RgbaPngEncoder
import de.heckenmann.danny.protocol.MAX_FILE_CONTENT_RANGE_BYTES
import de.heckenmann.danny.workspace.FakeWorkspaceFileStore
import de.heckenmann.danny.workspace.WorkspaceFileService
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasCaptureServiceTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun `capture uses managed image bytes and survives document reload`() {
        val workspace = workspace()
        val fixture = RgbaPngEncoder.encodeArgb(2, 2, IntArray(4) { RED })
        val record = workspace.createManagedFile("imports", "fixture.png", fixture, "image/png")
        val service = InMemoryCanvasService(workspace)
        service.insertImage(workspace.resolveManagedPath(record.relativePath).toString())

        val original = service.captureImage("png")
        val reloaded = InMemoryCanvasService(workspace).captureImage("png")
        assertContentEquals(original.bytes, reloaded.bytes)
        Image.makeFromEncoded(reloaded.bytes).use { image ->
            Bitmap.makeFromImage(image).use { assertEquals(RED, it.getColor(160, 120)) }
        }
    }

    @Test
    fun `capture rejects external image paths without reading them`() {
        val service = InMemoryCanvasService(workspace())
        val external = Files.write(temp.resolve("external.png"), RgbaPngEncoder.encodeArgb(1, 1, intArrayOf(RED)))
        service.insertImage(external.toString())

        assertFailsWith<CanvasOperationException> { service.captureImage("png") }
    }

    @Test
    fun `oversized capture fails safely and leaves infinite editing coordinates unchanged`() {
        val service = InMemoryCanvasService(workspace())
        val expected = service.drawRect(100_000.0, 100_000.0, 10.0, 10.0, "#FFFFFF", null)

        assertFailsWith<CanvasOperationException> { service.captureImage("png") }
        assertEquals(expected, service.snapshot())
        assertEquals(expected.figures, InMemoryCanvasService(service.workspaceFileService).snapshot().figures)
    }

    @Test
    fun `capture renders a managed PNG spanning multiple file ranges`() {
        val workspace = workspace()
        val random = Random(4968)
        val sourcePixels = IntArray(512 * 256) { random.nextInt() or 0xFF000000.toInt() }
        val fixture = RgbaPngEncoder.encodeArgb(512, 256, sourcePixels)
        // Keep the fixture beyond one chunk without raising the canvas limit.
        assertTrue(fixture.size > MAX_FILE_CONTENT_RANGE_BYTES)
        val record = workspace.createManagedFile("imports", "multiple-ranges.png", fixture, "image/png")
        val service = InMemoryCanvasService(workspace)
        service.insertImage(record.relativePath)

        val captured = service.captureImage("png")
        val preview = service.captureCanvasPreview(null, null)
        assertContentEquals(captured.bytes, preview.image.bytes)
        Image.makeFromEncoded(captured.bytes).use { image ->
            Bitmap.makeFromImage(image).use { bitmap ->
                assertTrue((100..170).map { bitmap.getColor(it, 120) }.toSet().size > 8)
            }
        }
    }

    @Test
    fun `oversized workspace image fails without a content reconciliation or an editable change`() {
        val store = FakeWorkspaceFileStore()
        val workspace = WorkspaceFileService(store, temp.resolve("data/agent.db").toString())
        val service = InMemoryCanvasService(workspace)
        val image = workspace.workspaceRoot().resolve("oversized.png")
        // A sparse file makes this a size check, not a decoder test.
        java.nio.channels.FileChannel.open(image, java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE).use {
            it.write(java.nio.ByteBuffer.wrap(byteArrayOf(0)), CanvasCaptureLimits.MAX_IMAGE_BYTES)
        }
        val original = service.insertImage("oversized.png")

        assertFailsWith<CanvasOperationException> { service.captureImage("png") }
        val record = assertNotNull(store.getWorkspaceFileByPath("oversized.png"))
        assertNull(record.sha256)
        assertEquals(CanvasCaptureLimits.MAX_IMAGE_BYTES + 1, record.sizeBytes)
        assertEquals(original, service.snapshot())
    }

    private fun workspace() = WorkspaceFileService(FakeWorkspaceFileStore(), temp.resolve("data/agent.db").toString())

    private companion object {
        const val RED = 0xFFFF0000.toInt()
    }
}
