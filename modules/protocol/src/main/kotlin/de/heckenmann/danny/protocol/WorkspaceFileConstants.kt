/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

/** MIME type used for editable Danny canvas documents. */
const val CANVAS_MIME_TYPE: String = "application/vnd.danny.canvas+xml"

/** Maximum size of the legacy inline payload for bounded imports and generated content. Not a file size limit. */
const val MAX_INLINE_WORKSPACE_PAYLOAD_BYTES: Long = 50L * 1024L * 1024L

/** Maximum image payload returned to the presentation for Markdown rendering. */
const val MAX_MARKDOWN_IMAGE_BYTES: Long = 32L * 1024L * 1024L

/** Maximum width or height accepted for a Markdown image. */
const val MAX_MARKDOWN_IMAGE_DIMENSION: Int = 16_384

/** Maximum decoded pixels accepted for a Markdown image. */
const val MAX_MARKDOWN_IMAGE_PIXELS: Long = 64_000_000L

/** Maximum binary payload in a single workspace upload chunk. */
const val MAX_WORKSPACE_UPLOAD_CHUNK_BYTES: Int = 256 * 1024

/** Maximum encoded image payload for Canvas preview and image import. */
const val MAX_CANVAS_PREVIEW_SOURCE_BYTES: Int = 16 * 1024 * 1024
