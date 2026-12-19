/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.protocol.CanvasChangeActor
import org.springframework.stereotype.Component

/** Supplies trusted origin metadata around synchronous application boundary calls. */
@Component
class CanvasChangeActorContext {
    private val current = ThreadLocal.withInitial { CanvasChangeActor.USER to "edit" }

    /** Returns the trusted actor for the current thread. */
    fun actor(): CanvasChangeActor = current.get().first

    /** Returns the operation label for the current thread. */
    fun operation(): String = current.get().second

    /**
     * Runs one synchronous mutation under scoped trusted actor metadata.
     *
     * @param actor Trusted caller origin selected by the application boundary
     * @param operation Stable operation name recorded in the change feed
     * @param block Synchronous operation to execute
     * @return The operation result
     */
    fun <T> withActor(
        actor: CanvasChangeActor,
        operation: String = "edit",
        block: () -> T,
    ): T {
        val previous = current.get()
        current.set(actor to operation)
        return try {
            block()
        } finally {
            current.set(previous)
        }
    }
}
