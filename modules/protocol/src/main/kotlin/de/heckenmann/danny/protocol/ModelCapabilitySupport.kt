/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import de.heckenmann.danny.model.capabilitySupport

/** Protocol-visible evidence state, shared with the pure model domain. */
typealias CapabilitySupport = de.heckenmann.danny.model.CapabilitySupport

/** Canonical capability key used when staging a targeted manual override. */
fun capabilityKey(value: String): String =
    de.heckenmann.danny.model
        .capabilityKey(value)

/** Resolves model features with the same evidence semantics as the server. */
fun ProviderModel.capabilitySupport(capability: String): CapabilitySupport =
    capabilitySupport(capability, capabilities, capabilitiesComplete, capabilityOverrides)
