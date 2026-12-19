/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.protocol.LifecyclePort
import org.springframework.stereotype.Component

/** Spring-owned lifecycle state used by the desktop host during application shutdown. */
@Component
class ApplicationLifecycle : LifecyclePort {
    @Volatile
    override var closing: Boolean = false

    override fun beginShutdown() {
        closing = true
    }
}
