/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Typed arguments of the provider model selection RPC. */
@Serializable
data class ProviderModelSelection(
    /** Provider that owns the model being selected. */
    val providerId: String,
    /** Model identifier within the selected provider. */
    val modelId: String,
)

/** Typed arguments of the provider profiles replacement RPC. */
@Serializable
data class ProviderProfilesReplacement(
    /** Complete replacement catalog to persist. */
    val profiles: List<ProviderProfile>,
    /** Catalog observed by the editor; stale values must not overwrite newer changes. */
    val expectedProfiles: List<ProviderProfile>,
)

/** Typed arguments of the task model assignments replacement RPC. */
@Serializable
data class TaskModelAssignmentsReplacement(
    /** Complete replacement set of task-specific model selections. */
    val assignments: List<TaskModelAssignment>,
    /** Assignments observed by the editor before making changes. */
    val expectedAssignments: List<TaskModelAssignment>,
)

/** Typed arguments of the provider capability request RPC. */
@Serializable
data class ProviderCapabilityRequest(
    /** Provider that owns the model being checked. */
    val providerId: String,
    /** Model to inspect within the selected provider. */
    val modelId: String,
    /** Capability to check for the specified model. */
    val capability: String,
)
