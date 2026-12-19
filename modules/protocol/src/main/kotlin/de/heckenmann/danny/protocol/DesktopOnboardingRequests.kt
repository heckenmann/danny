/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Typed arguments of the onboarding validate RPC. */
@Serializable
data class OnboardingValidateRequest(
    /** Staged provider settings to check without committing onboarding. */
    val draft: OnboardingProviderDraft,
    /** Identifier of the model to validate for the staged provider. */
    val modelId: String,
)

/** Typed arguments of the onboarding finish RPC. */
@Serializable
data class OnboardingFinishRequest(
    /** Provider settings to persist after successful validation. */
    val draft: OnboardingProviderDraft,
    /** Model selected for the initial main-agent configuration. */
    val model: ProviderModel,
    /** Server-issued fingerprint tying completion to the validated settings. */
    val validationFingerprint: String,
)
