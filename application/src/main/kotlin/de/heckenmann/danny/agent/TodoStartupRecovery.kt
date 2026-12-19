/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

import de.heckenmann.danny.todo.TodoManager
import de.heckenmann.danny.todo.TodoStatus
import de.heckenmann.danny.todo.TodoTerminalReason

/** Makes orphaned execution state restartable without replaying unknown external side effects. */
internal fun recoverInterruptedTodos(manager: TodoManager) {
    manager.getAll().filter { it.status == TodoStatus.IN_PROGRESS }.forEach { todo ->
        manager.cancelTodo(
            todo.id,
            TodoTerminalReason.INTERRUPTED,
            "Execution was interrupted by a server restart. Inspect existing work before explicitly retrying.",
            expected = todo,
        )
    }
}
