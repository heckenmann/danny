/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.AgentManager
import de.heckenmann.danny.agent.tools.api.TodoToolPort
import de.heckenmann.danny.testsupport.TestPersistence

/** Isolates persisted todo CRUD tests from the autonomous execution coordinator. */
internal fun todosToolWithoutScheduling(
    db: TestPersistence,
    manager: AgentManager,
): TodosTool {
    val adapter = TodoToolPortAdapter(db, db, { manager.todoManager }, { manager })
    val port =
        object : TodoToolPort by adapter {
            override fun start(id: String): Boolean = true
        }
    return TodosTool(port)
}
