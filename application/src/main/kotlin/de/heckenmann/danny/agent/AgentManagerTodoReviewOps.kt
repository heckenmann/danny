/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

import de.heckenmann.danny.todo.TodoChangeType
import de.heckenmann.danny.todo.TodoStatus
import de.heckenmann.danny.todo.TodoTerminalReason

/** Registers main-agent reviews for terminal todo transitions. */
internal fun AgentManager.registerTodoTerminalReviewListener(): AutoCloseable =
    todoEventBus.addListener { change ->
        if (lifecycle.closing || change.terminalReason == TodoTerminalReason.DECOMPOSED) return@addListener
        val todo = change.todo ?: return@addListener
        if (change.type != TodoChangeType.UPDATED) return@addListener
        if (change.previousStatus == null || change.previousStatus == todo.status) return@addListener
        when (todo.status) {
            TodoStatus.COMPLETED, TodoStatus.CANCELLED ->
                if (todo.status == TodoStatus.COMPLETED && change.approval != null) {
                    todoTrigger.publishApprovedResult(todo, change.approval)
                } else {
                    todoTrigger.trigger(todo, change.terminalReason ?: TodoTerminalReason.USER_CANCELLED)
                }
            else -> Unit
        }
    }
