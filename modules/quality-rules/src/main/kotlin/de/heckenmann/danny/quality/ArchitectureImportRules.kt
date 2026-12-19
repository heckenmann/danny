/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.quality

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Location
import dev.detekt.api.Rule
import dev.detekt.api.RuleName
import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider
import dev.detekt.api.SourceLocation
import dev.detekt.api.TextLocation
import dev.detekt.api.valueOrDefault
import dev.detekt.rules.style.ForbiddenImport
import org.jetbrains.kotlin.psi.KtFile
import java.nio.file.Path

/** Registers the repository's non-suppressible architecture import policy. */
class ArchitectureImportRules : RuleSetProvider {
    override val ruleSetId = RuleSetId("danny-architecture")

    override fun instance(): RuleSet = RuleSet(ruleSetId, listOf(::ArchitectureImport))
}

internal class ArchitectureImport(
    config: Config,
) : Rule(config, "Forbidden architectural import.") {
    // Detekt reserves this rule name for rules that bypass source suppressions.
    override val ruleName = RuleName("ForbiddenSuppress")

    private val sourceBoundary = config.valueOrDefault("sourceBoundary", "")

    override fun visit(root: KtFile) {
        val prohibitedImports = ForbiddenImport(config).visitFile(root, languageVersionSettings)
        prohibitedImports.forEach(::report)

        val boundary = sourceBoundaryPattern(sourceBoundary) ?: return
        val reportedOffsets = prohibitedImports.map { it.entity.location.text.start }
        val reportedReferences =
            root.importDirectives
                .filter { directive -> reportedOffsets.any { directive.textRange.containsOffset(it) } }
                .mapNotNull { directive ->
                    directive.importedReference?.textRange?.let { reference ->
                        val dotAfterStarReference = directive.isAllUnder && root.text.getOrNull(reference.endOffset) == '.'
                        reference.startOffset until (reference.endOffset + if (dotAfterStarReference) 1 else 0)
                    }
                }

        // Only delegate the exact imported reference that Detekt reported. Aliases, comments,
        // qualified uses and legacy matches outside the Detekt globs still need the old check.
        boundary
            .findAll(root.text)
            .filterNot { match ->
                reportedReferences.any { range -> match.range.first in range && match.range.last in range }
            }.forEach { match ->
                report(Finding(sourceEntity(root, match.range), "Forbidden $sourceBoundary source reference '${match.value}'."))
            }
    }
}

private fun sourceBoundaryPattern(policy: String): Regex? =
    when (policy) {
        "" -> null
        "ui-backend" -> uiBackendReference
        "reactor" -> reactorReference
        "autonomous-reactor" -> autonomousReactorReference
        "desktop-api" -> desktopApiReference
        else -> error("Unknown architecture source boundary '$policy'.")
    }

private val uiBackendReference =
    Regex("""org\.springframework|de\.heckenmann\.danny\.(agent|config|error|knowledge|server|todo|workspace)""")
private val reactorReference = Regex("""\breactor\.""")
private val autonomousReactorReference = Regex("""kotlinx\.coroutines|\bsuspend\s+fun\b|\.block(?:Required)?\s*\(|\brunBlocking\b""")
private val desktopApiReference =
    listOf(
        "java.awt",
        "javax.swing",
        "swingutilities",
        "jframe",
        "jpanel",
        "jcomponent",
        "javax.imageio",
        "swingfxutils",
        "bufferedimage",
        "imageio",
        "pdfbox.rendering",
        "org.openjfx",
        "javafx-controls",
        "javafx-fxml",
        "javafx-graphics",
        "javafx-base",
        "javafx-swing",
        "openjfx",
        "javafx",
        "apple.awt",
    ).joinToString("|", transform = Regex::escape)
        .toRegex(RegexOption.IGNORE_CASE)

internal fun sourceEntity(
    file: KtFile,
    range: IntRange,
): Entity {
    val document = checkNotNull(file.viewProvider.document)

    fun position(offset: Int): SourceLocation {
        val line = document.getLineNumber(offset)
        return SourceLocation(line + 1, offset - document.getLineStartOffset(line) + 1)
    }

    val start = range.first
    val end = (range.last + 1).coerceAtMost(file.textLength)
    val location = Location(position(start), position(end), TextLocation(start, end), Path.of(file.virtualFilePath))
    return Entity.from(file, location)
}
