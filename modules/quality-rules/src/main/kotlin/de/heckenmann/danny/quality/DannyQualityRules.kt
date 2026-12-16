package de.heckenmann.danny.quality

import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider

/** Registers repository-specific Kotlin architecture rules with Detekt. */
<<<<<<<< HEAD:modules/quality-rules/src/main/kotlin/de/heckenmann/danny/quality/DannyQualityRules.kt
class DannyQualityRules : RuleSetProvider {
========
class VisualAgentQualityRules : RuleSetProvider {
>>>>>>>> origin/codex/issue-700-data-property-kdoc:modules/quality-rules/src/main/kotlin/de/heckenmann/danny/quality/VisualAgentQualityRules.kt
    override val ruleSetId = RuleSetId("danny")

    override fun instance(): RuleSet = RuleSet(ruleSetId, listOf(::DataClassPropertyKDoc))
}
