/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.model

/** Request-scoped image supplied to exactly one transient provider continuation. */
data class ModelContinuationMedia(
    /** Media type used for the provider attachment; the canvas collector accepts only PNG. */
    val mimeType: String,
    /** Encoded image data attached to the next provider continuation. */
    val bytes: ByteArray,
    /** Text sent alongside the image to explain the attachment to the model. */
    val prompt: String,
)

/** Bounded holder shared by one provider prompt and its native tool callbacks. */
class ModelContinuationMediaCollector {
    private val lock = Any()
    private val queued = mutableListOf<ModelContinuationMedia>()

    /** Adds one bounded image; previews never enter serialized tool results or conversation rows. */
    fun add(media: ModelContinuationMedia) {
        require(media.mimeType == "image/png") { "Canvas previews must be PNG images" }
        require(media.bytes.size in 1..MAX_CONTINUATION_IMAGE_BYTES) { "Canvas preview exceeds the continuation image limit" }
        synchronized(lock) {
            require(queued.isEmpty()) { "Only one canvas preview can be attached per model step" }
            queued += media.copy(bytes = media.bytes.clone())
        }
    }

    /** Atomically consumes queued previews for the next provider continuation. */
    fun take(): List<ModelContinuationMedia> =
        synchronized(lock) {
            queued.toList().also { queued.clear() }
        }

    /** Defines where preview data is stored and how large a queued preview may be. */
    companion object {
        const val CONTEXT_KEY = "modelContinuationMediaCollector"
        const val VISION_SUPPORTED_CONTEXT_KEY = "modelSupportsVisionInput"
        const val PREVIEW_MESSAGE_METADATA_KEY = "dannyCanvasPreview"
        const val MAX_CONTINUATION_IMAGE_BYTES = 8 * 1024 * 1024
    }
}
