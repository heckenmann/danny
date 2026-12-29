/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.canvas.prepareCanvasImage
import de.heckenmann.danny.ui.canvas.readCanvasImageSource
import de.heckenmann.danny.ui.components.ButtonLabel
import de.heckenmann.danny.ui.modal.ComposeContentModal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image

private const val WORKSPACE_IMAGE_PREVIEW_SIDE = 1_536

/** Limits the first-party preview action to common raster formats supported by the Skia decoder. */
internal fun WorkspaceFile.isPreviewableRasterImage(): Boolean {
    val mime = mimeType.substringBefore(';').trim().lowercase()
    val extension = relativePath.substringAfterLast('.', "").lowercase()
    return if (mime.isEmpty() || mime == GENERIC_BINARY_MIME_TYPE) {
        extension in SUPPORTED_RASTER_IMAGE_EXTENSIONS
    } else {
        mime in SUPPORTED_RASTER_IMAGE_MIME_TYPES
    }
}

/** Opens a bounded, first-party preview for one selected managed raster image. */
internal fun workspaceImagePreviewModal(
    file: WorkspaceFile,
    files: WorkspaceFilePort,
): ComposeContentModal =
    ComposeContentModal(title = file.originalName) {
        WorkspaceImagePreview(file, files)
    }

/** Shows a bounded image preview with loading, retry, and safe failure states. */
@Composable
private fun WorkspaceImagePreview(
    file: WorkspaceFile,
    files: WorkspaceFilePort,
) {
    var bitmap by remember(file.id, files) { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember(file.id, files) { mutableStateOf(true) }
    var failed by remember(file.id, files) { mutableStateOf(false) }
    var attempt by remember(file.id, files) { mutableStateOf(0) }

    LaunchedEffect(file.id, files, attempt) {
        bitmap = null
        failed = false
        loading = true
        try {
            val source = withContext(Dispatchers.IO) { files.readCanvasImageSource(file.id) }
            val prepared =
                withContext(Dispatchers.Default) {
                    prepareCanvasImage(source, maxPreviewSide = WORKSPACE_IMAGE_PREVIEW_SIDE)
                }
            checkNotNull(prepared) { "Unsupported or invalid image." }
            bitmap =
                withContext(Dispatchers.Default) {
                    Image.makeFromEncoded(prepared.png).use { it.toComposeImageBitmap() }
                }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            if (currentCoroutineContext().isActive) loading = false
        }
    }

    Box(
        modifier = Modifier.widthIn(max = 1_000.dp).fillMaxWidth().heightIn(min = 180.dp, max = 700.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loading -> {
                CircularProgressIndicator()
                Text("Loading image preview…", modifier = Modifier.align(Alignment.BottomCenter))
            }
            failed || bitmap == null -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("This image could not be previewed.")
                    TextButton(onClick = { attempt++ }) { ButtonLabel(Icons.Filled.Refresh, "Retry") }
                }
            }
            else -> {
                Image(
                    bitmap = checkNotNull(bitmap),
                    contentDescription = "Preview of ${file.originalName}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

private val SUPPORTED_RASTER_IMAGE_MIME_TYPES = setOf("image/png", "image/jpeg", "image/gif")
private val SUPPORTED_RASTER_IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "gif")
private const val GENERIC_BINARY_MIME_TYPE = "application/octet-stream"
