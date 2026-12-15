package de.heckenmann.visualagent.quality

import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider

/** Registers repository-specific Kotlin architecture rules with Detekt. */
class VisualAgentQualityRules : RuleSetProvider {
    override val ruleSetId = RuleSetId("visual-agent")

    override fun instance(): RuleSet = RuleSet(ruleSetId, listOf(::DataClassPropertyKDoc))
}
