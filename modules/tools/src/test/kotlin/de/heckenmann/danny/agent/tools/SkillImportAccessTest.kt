/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.task.TaskPolicy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** Skill import does not implicitly grant a model the ability to read workspace files. */
class SkillImportAccessTest {
    @Test
    fun `a missing grant cannot be supplied by the requested path`() {
        assertThrows<IllegalArgumentException> { requireSkillImportAccess(emptyMap(), "skills/example") }
        assertThrows<IllegalArgumentException> {
            requireSkillImportAccess(mapOf("enabledTools" to setOf("skills")), "workspace:file")
        }
    }

    @Test
    fun `an unscoped workspace reader may snapshot a directory`() {
        requireSkillImportAccess(mapOf("enabledTools" to setOf("skills", "workspace:file")), "skills/example")
        requireSkillImportAccess(taskContext(TaskPolicy()), "skills/example")
    }

    @Test
    fun `a task must allow both listing and reading`() {
        for (action in listOf("list", "readText")) {
            assertThrows<IllegalArgumentException> {
                requireSkillImportAccess(
                    taskContext(TaskPolicy(actions = mapOf("workspace:file" to listOf(action)))),
                    "skills/example",
                )
            }
        }
        assertThrows<IllegalArgumentException> {
            requireSkillImportAccess(taskContext(TaskPolicy(tools = listOf("skills"))), "skills/example")
        }
    }

    @Test
    fun `resource scope and revocation fail closed`() {
        assertThrows<IllegalArgumentException> {
            requireSkillImportAccess(taskContext(TaskPolicy(resources = listOf("skills/example"))), "skills/example")
        }
        assertThrows<IllegalStateException> {
            requireSkillImportAccess(taskContext(TaskPolicy(), current = false), "skills/example")
        }
    }

    private fun taskContext(
        policy: TaskPolicy,
        current: Boolean = true,
    ): Map<String, Any> =
        mapOf(
            "enabledTools" to setOf("skills", "workspace:file"),
            "taskToolAccess" to TaskToolAccess(policy, { setOf("skills", "workspace:file") }, { current }),
        )
}
