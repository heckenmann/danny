/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Direct-user administration for one terminal execution target. */
interface TerminalConsentPort {
    /** Returns the current consent and launch readiness for the target. */
    fun snapshot(): TerminalConsentSnapshot

    /** Records the user's confirmed consent or revokes it and stops active invocations. */
    fun setEnabled(enabled: Boolean): TerminalConsentSnapshot

    /** Records the desktop user’s confirmed unrestricted terminal consent. */
    fun setUnrestricted(): TerminalConsentSnapshot = error("Unrestricted terminal access is unavailable.")
}

/** State displayed by the terminal consent control for a single host. */
@Serializable
data class TerminalConsentSnapshot(
    /** Whether the user has explicitly enabled this host. */
    val enabled: Boolean,
    /** Whether the host can currently accept new consent. */
    val canEnable: Boolean,
    /** Which host and OS account are used for execution. */
    val executionNotice: String,
    /** Current directory labels and access modes. */
    val directories: List<String>,
    /** Whether the user authorized execution without a sandbox. */
    val unrestricted: Boolean = false,
    /** Whether the server has a supported native shell for unrestricted execution. */
    val canEnableUnrestricted: Boolean = false,
)
