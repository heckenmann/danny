/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import org.yaml.snakeyaml.error.YAMLException
import java.nio.charset.CharacterCodingException

/**
 * Parsed view of an Agent Skills manifest. The workspace copy of SKILL.md remains authoritative.
 *
 * @property name Validated bundle directory name.
 * @property description Searchable description from YAML front matter.
 * @property instructions Markdown instructions loaded from the managed file.
 */
internal data class AgentSkillManifest(
    val name: String,
    val description: String,
    val instructions: String,
)

private const val MAX_MANIFEST_BYTES = 256 * 1024
private const val MAX_FRONT_MATTER_CHARS = 32 * 1024
private val skillNamePattern = Regex("[a-z0-9]+(?:-[a-z0-9]+)*")

/** Parses only data from a bounded UTF-8 manifest; no tags can instantiate application objects. */
internal fun parseAgentSkillManifest(
    directoryName: String,
    bytes: ByteArray,
): AgentSkillManifest {
    require(bytes.size <= MAX_MANIFEST_BYTES) { "SKILL.md exceeds the 256 KiB manifest limit." }
    val lines =
        try {
            bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF").lines()
        } catch (_: CharacterCodingException) {
            throw IllegalArgumentException("SKILL.md must be UTF-8.")
        }
    require(lines.firstOrNull() == "---") { "SKILL.md must begin with YAML front matter." }
    val end = lines.indices.firstOrNull { it > 0 && lines[it] == "---" }
    require(end != null) { "SKILL.md YAML front matter is not closed." }
    val yaml = lines.subList(1, end).joinToString("\n")
    require(yaml.length <= MAX_FRONT_MATTER_CHARS) { "SKILL.md YAML front matter exceeds its size limit." }
    val options =
        LoaderOptions().apply {
            isAllowDuplicateKeys = false
            allowRecursiveKeys = false
            maxAliasesForCollections = 0
            nestingDepthLimit = 12
            codePointLimit = MAX_FRONT_MATTER_CHARS
        }
    val fields =
        try {
            Yaml(SafeConstructor(options)).load<Any?>(yaml) as? Map<*, *>
        } catch (_: YAMLException) {
            throw IllegalArgumentException("SKILL.md contains invalid or unsupported YAML front matter.")
        }
    require(fields != null) { "SKILL.md YAML front matter must be a mapping." }
    val name = fields["name"] as? String
    require(name != null && name.length in 1..64 && skillNamePattern.matches(name) && name == directoryName) {
        "SKILL.md name must match the directory and use lowercase letters, digits and single hyphens."
    }
    val description = fields["description"] as? String
    require(description != null && description.isNotBlank() && description.codePointCount(0, description.length) <= 1024) {
        "SKILL.md must contain a non-blank description of at most 1024 characters."
    }
    return AgentSkillManifest(name, description, lines.drop(end + 1).joinToString("\n"))
}
