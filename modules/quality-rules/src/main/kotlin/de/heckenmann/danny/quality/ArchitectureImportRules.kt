/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.quality

import dev.detekt.api.Config
import dev.detekt.api.Rule
import dev.detekt.api.RuleName
import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider
import dev.detekt.rules.style.ForbiddenImport
import org.jetbrains.kotlin.psi.KtFile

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

    override fun visit(root: KtFile) {
        ForbiddenImport(config).visitFile(root, languageVersionSettings).forEach(::report)
    }
}
