/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

/** Bounds enforced by the local reader and independently by the destination. */
object LocalSkillBundleLimits {
    const val MAX_ENTRIES = 256
    const val MAX_FILE_BYTES = 4 * 1024 * 1024
    const val MAX_BUNDLE_BYTES = 16 * 1024 * 1024
    const val MAX_PATH_LENGTH = 240
    const val MAX_PATH_DEPTH = 16
    const val MAX_CHUNK_BYTES = 64 * 1024
}

/**
 * Snapshot of a user-selected skill folder, with no absolute path.
 *
 * @property directoryName Leaf name of the selected folder.
 * @property entries Complete list of files and explicit directories.
 */
data class LocalSkillBundle(
    val directoryName: String,
    val entries: List<LocalSkillBundleEntry>,
)

/**
 * One item relative to the selected bundle.
 *
 * @property path Slash-separated relative path.
 * @property bytes Original file contents, or null for a directory.
 */
data class LocalSkillBundleEntry(
    val path: String,
    val bytes: ByteArray?,
)
