/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.orchestration

import de.heckenmann.danny.task.TaskContract
import de.heckenmann.danny.task.TaskCriterion
import de.heckenmann.danny.task.TaskDeliverable

/** Independent output/criterion fixture for structured planner regression tests. */
internal fun planningContract(objective: String): TaskContract =
    TaskContract(
        objective = objective,
        deliverables =
            listOf(
                TaskDeliverable("inspection", "Module report", "inspection.txt"),
                TaskDeliverable("pipeline", "Pipeline", "pipeline.txt"),
            ),
        criteria =
            listOf(
                TaskCriterion("inspect", "Inspect modules", "inspection"),
                TaskCriterion("implement", "Implement pipeline", "pipeline"),
            ),
    )

/** Schema-independent provider fallback still undergoes strict server validation. */
internal val independentPlan = """{
    "independent":true,
    "children":[
        {"description":"Inspect modules","criterionIds":["inspect"]},
        {"description":"Implement pipeline","criterionIds":["implement"]}
    ]
}"""
