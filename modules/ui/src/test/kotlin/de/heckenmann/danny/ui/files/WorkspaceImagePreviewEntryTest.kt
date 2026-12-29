/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMultiModalInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.CanvasPort
import de.heckenmann.danny.protocol.MAX_CANVAS_PREVIEW_SOURCE_BYTES
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceFileRead
import de.heckenmann.danny.ui.CompletionIdlingResource
import de.heckenmann.danny.ui.awaitCompletion
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Verifies safe image preview entry and its managed workspace read lifecycle. */
class WorkspaceImagePreviewEntryTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `preview action decodes a bounded managed raster image`() {
        val bytes = png()
        val file = workspaceFile("photo.png", "image/png", bytes.size.toLong())
        val workspace = workspaceWith(file)
        every { workspace.openFileRead(file.id) } returns WorkspaceFileRead("preview-read", bytes.size.toLong())
        every { workspace.readFileRange("preview-read", any(), any()) } answers {
            val offset = secondArg<Long>().toInt()
            if (offset >= bytes.size) byteArrayOf() else bytes.copyOfRange(offset, minOf(bytes.size, offset + thirdArg<Int>()))
        }
        every { workspace.closeFileRead("preview-read") } returns Unit

        openFilesPanel(workspace, file)

        composeTestRule.onNodeWithContentDescription("File actions for photo.png").performClick()
        composeTestRule.onNodeWithText("Preview image").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodes(hasContentDescription("Preview of photo.png"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        verify(exactly = 1) { workspace.openFileRead(file.id) }
        verify(exactly = 1) { workspace.closeFileRead("preview-read") }
    }

    @Test
    fun `context menu opens the managed raster preview`() {
        val bytes = png()
        val file = workspaceFile("context.png", "image/png", bytes.size.toLong())
        val workspace = workspaceWith(file)
        every { workspace.openFileRead(file.id) } returns WorkspaceFileRead("preview-read", bytes.size.toLong())
        every { workspace.readFileRange("preview-read", any(), any()) } answers {
            val offset = secondArg<Long>().toInt()
            if (offset >= bytes.size) byteArrayOf() else bytes.copyOfRange(offset, minOf(bytes.size, offset + thirdArg<Int>()))
        }
        every { workspace.closeFileRead("preview-read") } returns Unit

        openFilesPanel(workspace, file)

        composeTestRule.onNodeWithText("context.png").performMultiModalInput { mouse { rightClick() } }
        composeTestRule.onNodeWithText("Preview image").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodes(hasContentDescription("Preview of context.png"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        verify(exactly = 1) { workspace.closeFileRead("preview-read") }
    }

    @Test
    fun `focused single selection opens the managed raster preview with enter`() {
        val bytes = png()
        val file = workspaceFile("focused.png", "image/png", bytes.size.toLong())
        val workspace = workspaceWith(file)
        every { workspace.openFileRead(file.id) } returns WorkspaceFileRead("preview-read", bytes.size.toLong())
        every { workspace.readFileRange("preview-read", any(), any()) } answers {
            val offset = secondArg<Long>().toInt()
            if (offset >= bytes.size) byteArrayOf() else bytes.copyOfRange(offset, minOf(bytes.size, offset + thirdArg<Int>()))
        }
        every { workspace.closeFileRead("preview-read") } returns Unit

        openFilesPanel(workspace, file)

        composeTestRule.onNodeWithText("focused.png").performClick().performKeyInput { pressKey(Key.Enter) }
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodes(hasContentDescription("Preview of focused.png"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        verify(exactly = 1) { workspace.openFileRead(file.id) }
        verify(exactly = 1) { workspace.closeFileRead("preview-read") }
    }

    @Test
    fun `invalid image shows a retryable failure and closes its read ticket`() {
        val bytes = byteArrayOf(1, 2, 3)
        val file = workspaceFile("broken.jpg", "image/jpeg", bytes.size.toLong())
        val workspace = workspaceWith(file)
        every { workspace.openFileRead(file.id) } returns WorkspaceFileRead("preview-read", bytes.size.toLong())
        every { workspace.readFileRange("preview-read", any(), any()) } answers {
            val offset = secondArg<Long>().toInt()
            if (offset >= bytes.size) byteArrayOf() else bytes.copyOfRange(offset, minOf(bytes.size, offset + thirdArg<Int>()))
        }
        every { workspace.closeFileRead("preview-read") } returns Unit

        openFilesPanel(workspace, file)

        composeTestRule.onNodeWithContentDescription("File actions for broken.jpg").performClick()
        composeTestRule.onNodeWithText("Preview image").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodes(hasText("This image could not be previewed.")).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("This image could not be previewed.").assertExists()
        composeTestRule.onNodeWithText("Retry").assertExists()
        verify(exactly = 1) { workspace.closeFileRead("preview-read") }
    }

    @Test
    fun `failed range read can be retried successfully`() {
        val bytes = png()
        val file = workspaceFile("retry.png", "image/png", bytes.size.toLong())
        val workspace = workspaceWith(file)
        val readAttempts = AtomicInteger()
        every { workspace.openFileRead(file.id) } returns WorkspaceFileRead("preview-read", bytes.size.toLong())
        every { workspace.readFileRange("preview-read", any(), any()) } answers {
            if (readAttempts.getAndIncrement() == 0) error("temporary read failure")
            val offset = secondArg<Long>().toInt()
            if (offset >= bytes.size) byteArrayOf() else bytes.copyOfRange(offset, minOf(bytes.size, offset + thirdArg<Int>()))
        }
        every { workspace.closeFileRead("preview-read") } returns Unit

        openFilesPanel(workspace, file)

        composeTestRule.onNodeWithContentDescription("File actions for retry.png").performClick()
        composeTestRule.onNodeWithText("Preview image").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodes(hasText("This image could not be previewed.")).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Retry").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodes(hasContentDescription("Preview of retry.png")).fetchSemanticsNodes().isNotEmpty()
        }

        verify(exactly = 2) { workspace.openFileRead(file.id) }
        verify(exactly = 2) { workspace.closeFileRead("preview-read") }
    }

    @Test
    fun `dismissing preview cancels a read and closes its session`() {
        val bytes = png()
        val file = workspaceFile("cancel.png", "image/png", bytes.size.toLong())
        val workspace = workspaceWith(file)
        val readStarted = CountDownLatch(1)
        val finishRead = CountDownLatch(1)
        every { workspace.openFileRead(file.id) } returns WorkspaceFileRead("preview-read", bytes.size.toLong())
        every { workspace.readFileRange("preview-read", any(), any()) } answers {
            readStarted.countDown()
            check(finishRead.await(5, TimeUnit.SECONDS))
            val offset = secondArg<Long>().toInt()
            if (offset >= bytes.size) byteArrayOf() else bytes.copyOfRange(offset, minOf(bytes.size, offset + thirdArg<Int>()))
        }
        every { workspace.closeFileRead("preview-read") } returns Unit

        val modal = openFilesPanel(workspace, file)
        composeTestRule.onNodeWithContentDescription("File actions for cancel.png").performClick()
        composeTestRule.onNodeWithText("Preview image").performClick()
        composeTestRule.waitUntil(5_000) { readStarted.count == 0L }
        composeTestRule.runOnIdle { modal.value = null }
        finishRead.countDown()

        verify(timeout = 5_000, exactly = 1) { workspace.closeFileRead("preview-read") }
        composeTestRule.onNodeWithText("This image could not be previewed.").assertDoesNotExist()
    }

    @Test
    fun `oversized raster image is rejected before content transfer`() {
        val file = workspaceFile("large.png", "image/png", MAX_CANVAS_PREVIEW_SOURCE_BYTES.toLong() + 1)
        val workspace = workspaceWith(file)
        every { workspace.openFileRead(file.id) } returns
            WorkspaceFileRead("preview-read", MAX_CANVAS_PREVIEW_SOURCE_BYTES.toLong() + 1)
        every { workspace.closeFileRead("preview-read") } returns Unit

        openFilesPanel(workspace, file)

        composeTestRule.onNodeWithContentDescription("File actions for large.png").performClick()
        composeTestRule.onNodeWithText("Preview image").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodes(hasText("This image could not be previewed.")).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("This image could not be previewed.").assertExists()
        verify(exactly = 0) { workspace.readFileRange(any(), any(), any()) }
        verify(exactly = 1) { workspace.closeFileRead("preview-read") }
    }

    @Test
    fun `unsupported documents do not offer the raster preview action`() {
        assertFalse(workspaceFile("book.ods", "application/vnd.oasis.opendocument.spreadsheet", 64).isPreviewableRasterImage())
        assertFalse(workspaceFile("book.png", "application/pdf", 64).isPreviewableRasterImage())
        assertTrue(workspaceFile("photo.jpeg", "application/octet-stream", 64).isPreviewableRasterImage())
        assertTrue(workspaceFile("photo", "image/gif", 64).isPreviewableRasterImage())
    }

    @Test
    fun `unsupported documents do not show preview in file actions`() {
        val file = workspaceFile("book.ods", "application/vnd.oasis.opendocument.spreadsheet", 64)
        openFilesPanel(workspaceWith(file), file)

        composeTestRule.onNodeWithContentDescription("File actions for book.ods").performClick()
        composeTestRule.onNodeWithText("Preview image").assertDoesNotExist()
    }

    @Test
    fun `unsupported documents do not show preview in context menu`() {
        val file = workspaceFile("book.ods", "application/vnd.oasis.opendocument.spreadsheet", 64)
        openFilesPanel(workspaceWith(file), file)

        composeTestRule.onNodeWithText("book.ods").performMultiModalInput { mouse { rightClick() } }
        composeTestRule.onNodeWithText("Preview image").assertDoesNotExist()
    }

    private fun openFilesPanel(
        workspace: WorkspaceFilePort,
        file: WorkspaceFile,
    ): androidx.compose.runtime.MutableState<ComposeContentModal?> {
        val loaded = CompletionIdlingResource("workspace image row")
        every { workspace.listFiles() } answers {
            loaded.complete()
            listOf(file)
        }
        val modal = mutableStateOf<ComposeContentModal?>(null)
        val requester = ComposeModalRequester { modal.value = it as ComposeContentModal }
        val canvas = mockk<CanvasPort>(relaxed = true)
        val activity = mockk<ActivityPort>(relaxed = true)
        composeTestRule.awaitCompletion(loaded) {
            composeTestRule.setContent {
                MaterialTheme {
                    val current = modal.value
                    if (current == null) {
                        FilesPanel(workspace, canvas, requester, activity)
                    } else {
                        current.content { modal.value = null }
                    }
                }
            }
        }
        return modal
    }

    private fun workspaceWith(file: WorkspaceFile): WorkspaceFilePort =
        mockk<WorkspaceFilePort>(relaxed = true).also { workspace ->
            every { workspace.listFiles() } returns listOf(file)
            every { workspace.listDirectories() } returns emptyList()
            every { workspace.activeDownloads() } returns emptyList()
            every { workspace.addDownloadListener(any()) } returns AutoCloseable {}
            every { workspace.addListener(any()) } returns AutoCloseable {}
        }

    private fun workspaceFile(
        name: String,
        mimeType: String,
        sizeBytes: Long,
    ) = WorkspaceFile("workspace-image", name, name, mimeType, sizeBytes, "revision", "now", "now")

    private fun png(): ByteArray =
        Surface.makeRasterN32Premul(4, 3).use { surface ->
            surface.canvas.clear(0xff4492ef.toInt())
            surface.makeImageSnapshot().use { image ->
                checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { it.bytes }
            }
        }
}
