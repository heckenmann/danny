/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import de.heckenmann.danny.protocol.LocalSkillBundleLimits

/** Collects one desktop bundle stream in memory without touching the workspace or catalog. */
internal class LocalSkillBundleTransfer(
    private val directoryName: String,
) {
    private val entries = mutableListOf<AgentSkillBundleEntry>()
    private val seen = mutableSetOf<String>()
    private var active: PendingFile? = null
    private var totalBytes = 0
    private var closed = false

    /** Announces one new entry. Null size denotes a directory, zero denotes an empty file. */
    fun startEntry(
        path: String,
        sizeBytes: Int?,
    ) {
        require(!closed && active == null) { "A skill stream entry started before the previous entry finished." }
        require(entries.size < LocalSkillBundleLimits.MAX_ENTRIES) { "A skill stream has too many entries." }
        agentSkillPathComponents(path)
        require(path !in seen) { "A skill stream repeats an entry path." }
        if (sizeBytes == null) {
            entries.add(AgentSkillBundleEntry(path, null))
        } else {
            require(sizeBytes in 0..LocalSkillBundleLimits.MAX_FILE_BYTES) { "A skill stream file exceeds the 4 MiB limit." }
            require(totalBytes + sizeBytes <= LocalSkillBundleLimits.MAX_BUNDLE_BYTES) { "A skill stream exceeds the 16 MiB limit." }
            totalBytes += sizeBytes
            if (sizeBytes == 0) {
                entries.add(AgentSkillBundleEntry(path, ByteArray(0)))
            } else {
                active = PendingFile(path, ByteArray(sizeBytes))
            }
        }
        seen.add(path)
    }

    /** Appends a non-empty bounded frame to the sole outstanding file. */
    fun append(bytes: ByteArray) {
        require(!closed && bytes.size in 1..LocalSkillBundleLimits.MAX_CHUNK_BYTES) { "Invalid skill stream chunk size." }
        val file = requireNotNull(active) { "A skill stream sent data before its file entry." }
        require(bytes.size <= file.bytes.size - file.position) { "A skill stream file exceeds its declared size." }
        bytes.copyInto(file.bytes, file.position)
        file.position += bytes.size
        if (file.position == file.bytes.size) {
            entries.add(AgentSkillBundleEntry(file.path, file.bytes))
            active = null
        }
    }

    /** Accepts only a completed stream and validates the whole bundle before any external write. */
    fun finish(): ValidatedAgentSkillBundle {
        check(!closed) { "This skill stream has already ended." }
        closed = true
        require(active == null) { "A skill stream ended before all file bytes arrived." }
        return validateAgentSkillBundle(directoryName, entries)
    }

    private class PendingFile(
        val path: String,
        val bytes: ByteArray,
        var position: Int = 0,
    )
}
