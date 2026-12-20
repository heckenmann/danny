/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.quality

import dev.detekt.api.Config
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.RuleName
import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider
import dev.detekt.api.valueOrDefault
import org.jetbrains.kotlin.psi.KtFile
import java.nio.file.Files
import java.nio.file.Path

/** Registers repository-level Kotlin file policies which cannot be suppressed by a source file. */
class SourcePolicyRules : RuleSetProvider {
    override val ruleSetId = RuleSetId("danny-source-policy")

    override fun instance(): RuleSet = RuleSet(ruleSetId, listOf(::SourcePolicy))
}

internal class SourcePolicy(
    config: Config,
) : Rule(config, "Apply repository-wide Kotlin source policies.") {
    override val ruleName = RuleName("ForbiddenSuppress")

    private val policy = config.valueOrDefault("policy", "")
    private val maximumEffectiveLines = config.valueOrDefault("maximumEffectiveLines", 300)

    override fun visit(root: KtFile) {
        when (policy) {
            "effective-lines" -> checkEffectiveLines(root)
            "spdx-header" -> checkHeader(root)
            else -> error("Unknown Kotlin source policy '$policy'.")
        }
    }

    private fun checkEffectiveLines(root: KtFile) {
        val lines = effectiveKotlinLoc(root.text.lines())
        if (lines > maximumEffectiveLines) {
            report(
                Finding(
                    sourceEntity(root, 0..0),
                    "$lines effective Kotlin lines (maximum $maximumEffectiveLines). Split the file to bring it under the limit.",
                ),
            )
        }
    }

    private fun checkHeader(root: KtFile) {
        // Read real source lines so a byte-order mark removed by PSI does not hide a missing header.
        val path = Path.of(root.virtualFilePath)
        val lines = if (Files.isRegularFile(path)) Files.readAllLines(path) else root.text.lines()
        val mismatch = expectedHeader.indices.firstOrNull { lines.getOrNull(it) != expectedHeader[it] }
        if (mismatch != null) {
            reportHeader(root, mismatch, "SPDX header line ${mismatch + 1} must be '${expectedHeader[mismatch]}'.")
            return
        }
        val duplicateStart = (expectedHeader.size until lines.size).firstOrNull { lines[it].isNotBlank() } ?: return
        if (lines.drop(duplicateStart).take(expectedHeader.size) == expectedHeader) {
            reportHeader(root, duplicateStart, "Duplicate SPDX header.")
        }
    }

    private fun reportHeader(
        root: KtFile,
        line: Int,
        message: String,
    ) {
        val text = root.text
        val offset =
            text
                .lineSequence()
                .take(line)
                .sumOf { it.length + 1 }
                .coerceAtMost(text.length)
        report(Finding(sourceEntity(root, offset..offset), message))
    }
}

private val expectedHeader =
    listOf(
        "/*",
        " * SPDX-FileCopyrightText: 2026 heckenmann",
        " * SPDX-License-Identifier: MIT",
        " * Repository: https://github.com/heckenmann/danny",
        " */",
    )
