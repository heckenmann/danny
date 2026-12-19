/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.quality

import dev.detekt.api.Config
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.RuleName
import dev.detekt.rules.style.ForbiddenAnnotation
import org.jetbrains.kotlin.psi.KtFile

/** Uses Detekt's typed annotation rule without allowing it to suppress itself. */
internal class ForbiddenProductionSuppression(
    config: Config,
) : Rule(config, "Production suppressions are forbidden."),
    RequiresAnalysisApi {
    // Detekt reserves this rule name for rules that cannot be suppressed by source annotations.
    override val ruleName = RuleName("ForbiddenSuppress")

    override fun visit(root: KtFile) {
        ForbiddenAnnotation(config).visitFile(root, languageVersionSettings).forEach(::report)
    }
}
