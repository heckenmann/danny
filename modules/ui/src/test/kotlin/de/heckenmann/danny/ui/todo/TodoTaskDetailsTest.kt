/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.todo

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import de.heckenmann.danny.task.TaskAttemptResult
import de.heckenmann.danny.task.TaskCheckState
import de.heckenmann.danny.task.TaskContract
import de.heckenmann.danny.task.TaskCriterion
import de.heckenmann.danny.task.TaskObservation
import de.heckenmann.danny.task.TaskOutcome
import de.heckenmann.danny.task.WorkerHandoff
import org.junit.Rule
import org.junit.Test

class TodoTaskDetailsTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun `attempt details do not present unchecked worker claims as accepted`() {
        val contract = TaskContract(objective = "Grounded answer", criteria = listOf(TaskCriterion("fact", "Verify the fact")))
        val result =
            TaskAttemptResult(
                "todo",
                "worker",
                "execution",
                1,
                1,
                "worker/1",
                WorkerHandoff("Claims done", TaskOutcome.PRODUCED),
                emptyList(),
                listOf(TaskObservation("fact", TaskCheckState.NOT_CHECKED, "Missing evidence")),
            )
        rule.setContent { MaterialTheme { TodoTaskDetails(contract, listOf(result)) } }
        rule.onNodeWithText("Objective: Grounded answer").assertExists()
        rule.onNodeWithText("Attempt 1: Attempt only · PRODUCED").assertExists()
        rule.onNodeWithText("fact: NOT_CHECKED · Missing evidence").assertExists()
    }
}
