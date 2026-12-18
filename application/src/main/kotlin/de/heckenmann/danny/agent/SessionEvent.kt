/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

/**
 * Event emitted by AgentManager for session-level configuration changes.
 *
 * This allows UI components to synchronize state without polling.
 */
sealed interface SessionEvent {
    /**
     * A session setting was changed.
     *
     * @property key Setting key (e.g., "model", "streaming", "contextLength")
     * @property value New setting value
     */
    data class SettingChanged(
        val key: String,
        val value: Any,
    ) : SessionEvent
}
