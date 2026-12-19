/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.quality

import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider

/** Registers repository-specific Kotlin architecture rules with Detekt. */
class DannyQualityRules : RuleSetProvider {
    override val ruleSetId = RuleSetId("danny")

    override fun instance(): RuleSet = RuleSet(ruleSetId, listOf(::DataClassPropertyKDoc, ::ForbiddenProductionSuppression))
}
