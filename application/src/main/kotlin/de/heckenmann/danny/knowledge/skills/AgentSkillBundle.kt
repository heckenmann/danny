/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import de.heckenmann.danny.protocol.LocalSkillBundleLimits.MAX_BUNDLE_BYTES
import de.heckenmann.danny.protocol.LocalSkillBundleLimits.MAX_ENTRIES
import de.heckenmann.danny.protocol.LocalSkillBundleLimits.MAX_FILE_BYTES
import de.heckenmann.danny.protocol.LocalSkillBundleLimits.MAX_PATH_DEPTH
import de.heckenmann.danny.protocol.LocalSkillBundleLimits.MAX_PATH_LENGTH
import java.text.Normalizer
import java.util.Locale

/**
 * One user-selected bundle entry. Only declared directories and regular file bytes are supported.
 *
 * @property path Portable slash-separated path relative to the selected bundle.
 * @property bytes File bytes, or null for a directory.
 */
internal data class AgentSkillBundleEntry(
    val path: String,
    val bytes: ByteArray?,
)

/**
 * A validated, bounded bundle. Persist the original entry bytes, not a reconstruction of SKILL.md.
 *
 * @property manifest Parsed view of the root manifest for preview and indexing.
 * @property entries Entries in the original order, including explicitly supplied empty directories.
 */
internal data class ValidatedAgentSkillBundle(
    val manifest: AgentSkillManifest,
    val entries: List<AgentSkillBundleEntry>,
)

private val nonPortableCharacter = Regex("[\\p{Cntrl}<>:\"|?*\\\\]")
private val reservedFileName = Regex("(?:con|conin\\\$|conout\\\$|prn|aux|nul|com[0-9¹²³]|lpt[0-9¹²³])", RegexOption.IGNORE_CASE)

/** Original bundle path and entry kind used to detect cross-filesystem name collisions. */
private data class EntryLocation(
    /** Original case and normalization are preserved in the stored path. */
    val path: String,
    /** Whether the location may hold descendants. */
    val directory: Boolean,
)

/** Validates the complete transfer before any workspace write or catalog change. */
internal fun validateAgentSkillBundle(
    directoryName: String,
    entries: List<AgentSkillBundleEntry>,
): ValidatedAgentSkillBundle {
    require(entries.size <= MAX_ENTRIES) { "A skill bundle may contain at most 256 entries." }
    val locations = mutableMapOf<String, EntryLocation>()
    val explicit = mutableSetOf<String>()
    var totalBytes = 0L
    entries.forEach { entry ->
        require(explicit.add(entry.path)) { "A skill bundle contains a duplicate path." }
        val components = agentSkillPathComponents(entry.path)
        var prefix = ""
        components.forEachIndexed { index, component ->
            prefix = if (index == 0) component else "$prefix/$component"
            val location = EntryLocation(prefix, index < components.lastIndex || entry.bytes == null)
            val key = Normalizer.normalize(prefix.uppercase(Locale.ROOT), Normalizer.Form.NFC)
            val previous = locations.putIfAbsent(key, location)
            require(previous == null || previous == location) { "Skill bundle paths collide on a supported filesystem." }
            require(locations.size <= MAX_ENTRIES) { "A skill bundle may contain at most 256 files and directories." }
        }
        val size = entry.bytes?.size ?: 0
        require(size <= MAX_FILE_BYTES) { "A skill bundle file exceeds the 4 MiB limit." }
        totalBytes += size
        require(totalBytes <= MAX_BUNDLE_BYTES) { "A skill bundle exceeds the 16 MiB limit." }
    }
    val manifest = entries.firstOrNull { it.path == "SKILL.md" }?.bytes
    require(manifest != null) { "A skill bundle must contain a root SKILL.md file." }
    return ValidatedAgentSkillBundle(parseAgentSkillManifest(directoryName, manifest), entries.toList())
}

/** Accepts only portable bundle-relative path components, also used to check read requests. */
internal fun agentSkillPathComponents(relativePath: String): List<String> {
    require(relativePath.length in 1..MAX_PATH_LENGTH) { "Invalid skill bundle path length." }
    val components = relativePath.split('/')
    require(components.size <= MAX_PATH_DEPTH) { "Skill bundle paths may have at most 16 components." }
    require(
        components.all { component ->
            component.isNotEmpty() &&
                component != "." &&
                component != ".." &&
                !component.endsWith('.') &&
                !component.endsWith(' ') &&
                !nonPortableCharacter.containsMatchIn(component) &&
                !reservedFileName.matches(component.substringBefore('.').trimEnd(' '))
        },
    ) { "Skill bundle paths must be relative and portable." }
    return components
}
