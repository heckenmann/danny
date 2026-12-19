/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Server-owned progress state for the versioned first-run provider onboarding. */
enum class OnboardingStatus {
    NOT_STARTED,
    DISMISSED,
    COMPLETED,
}

/** Versioned onboarding state read only after a Danny server connection is ready. */
@Serializable
data class OnboardingState(
    /** Current progress through first-run provider setup. */
    val status: OnboardingStatus,
    /** Version of the onboarding workflow represented by this state. */
    val version: Int,
)

/** Safe provider information that never contains an existing credential. */
@Serializable
data class OnboardingProviderProfile(
    /** Persistent identifier used to select this provider. */
    val id: String,
    /** Display name shown in the provider picker. */
    val name: String,
    /** Adapter that determines the provider protocol. */
    val adapter: ProviderAdapter,
    /** Configured endpoint for requests to this provider. */
    val baseUrl: String,
    /** Whether a credential is already configured, without returning its value. */
    val credentialConfigured: Boolean,
    /** Whether the provider is available for selection. */
    val enabled: Boolean,
    /** Preferred model identifier for this provider. */
    val defaultModel: String,
    /** Known models offered for this profile. */
    val models: List<ProviderModel>,
    /** Authorization mechanism configured for the direct adapter. */
    val directAuthMode: DirectProviderAuthMode = DirectProviderAuthMode.API_KEY,
    /** Opaque reference to stored credential metadata, when present. */
    val credentialReference: String? = null,
)

/** Write-only instruction for the credential of one staged provider configuration. */
@Serializable
sealed interface CredentialUpdate {
    /** Keeps the currently configured credential on the selected Danny server. */
    @Serializable
    data object Unchanged : CredentialUpdate

    /** Removes the credential from the selected Danny server. */
    @Serializable
    data object Clear : CredentialUpdate

    /** Replaces the credential with a value that exists only in the transient client draft. */
    @Serializable
    data class Replace(
        /** Replacement secret consumed only by the credential write operation. */
        val value: String,
    ) : CredentialUpdate
}

/** One staged provider profile sent to the connected Danny server for onboarding. */
@Serializable
data class OnboardingProviderDraft(
    /** Identifier of the provider being configured. */
    val id: String,
    /** Display name to store for the provider. */
    val name: String,
    /** Adapter to use for this staged provider. */
    val adapter: ProviderAdapter,
    /** Endpoint to validate with the selected adapter. */
    val baseUrl: String,
    /** Write-only choice to retain or change the stored credential. */
    val credential: CredentialUpdate = CredentialUpdate.Unchanged,
    /** Whether the resulting provider should be enabled. */
    val enabled: Boolean = true,
    /** Preferred model identifier to persist with the provider. */
    val defaultModel: String = "",
    /** Authorization mechanism requested for the direct adapter. */
    val directAuthMode: DirectProviderAuthMode = DirectProviderAuthMode.API_KEY,
    /** Opaque reference to an existing credential, when supplied. */
    val credentialReference: String? = null,
)

/** Safe result of validating a staged provider or selected model. */
@Serializable
data class OnboardingValidationResult(
    /** Whether the staged readiness check succeeded. */
    val success: Boolean,
    /** Structured outcome used to choose the next onboarding action. */
    val code: OnboardingValidationCode,
    /** User-facing description of the validation outcome. */
    val message: String,
    /** Proof of the validated configuration when issued by the server. */
    val validationFingerprint: String? = null,
    /** Whether certificate trust must be resolved before validating again. */
    val certificateTrustRequired: Boolean = false,
)

/** Safe sub-agent summary shown during onboarding. */
@Serializable
data class OnboardingAgent(
    /** Persistent identifier for the created or existing sub-agent. */
    val id: String,
    /** Display name shown in the onboarding agent list. */
    val name: String,
    /** Responsibilities configured for this sub-agent. */
    val role: String,
)

/** Result of asking the configured main model to create an onboarding sub-agent. */
@Serializable
data class OnboardingAgentCreationResult(
    /** User-facing text returned by the agent creation request. */
    val message: String,
    /** Agent summaries to display after the creation request. */
    val agents: List<OnboardingAgent>,
    /** Whether the request actually created a sub-agent. */
    val agentCreated: Boolean = false,
)

/** Describes whether onboarding can ask the configured main model to create a sub-agent. */
@Serializable
data class OnboardingAgentCreationAvailability(
    /** Whether the configured main model can attempt to create a sub-agent. */
    val available: Boolean,
    /** User-facing reason the creation action is unavailable, when applicable. */
    val reason: String? = null,
    /** Whether onboarding may offer to switch to another model. */
    val canSelectAnotherModel: Boolean = false,
)

/** Provider readiness outcomes exposed without raw SDK exceptions or secret values. */
enum class OnboardingValidationCode {
    SUCCESS,
    AUTHENTICATION_FAILED,
    ENDPOINT_UNAVAILABLE,
    TLS_VERIFICATION_FAILED,
    INVALID_CONFIGURATION,
    PREREQUISITE_UNAVAILABLE,
    MODEL_UNAVAILABLE,
    VALIDATION_UNSUPPORTED,
}

/** Transport-neutral contract for the onboarding state and staged provider setup. */
interface OnboardingPort {
    /** Reads the current versioned onboarding state from the connected Danny server. */
    fun state(): OnboardingState

    /** Returns safe provider views without returning stored credential values. */
    fun providers(): List<OnboardingProviderProfile>

    /** Returns the current persisted sub-agent inventory without provider credentials or execution logs. */
    fun agents(): List<OnboardingAgent>

    /** Reports model and globally configured tool availability for the optional creation step. */
    fun agentCreationAvailability(): OnboardingAgentCreationAvailability

    /** Marks automatic onboarding as dismissed without changing provider configuration. */
    fun dismiss()

    /** Discovers structured selectable models for a staged provider without persisting the draft. */
    suspend fun discoverModels(draft: OnboardingProviderDraft): List<ProviderModel>

    /** Validates the staged provider and selected model without persisting the draft. */
    suspend fun validate(
        draft: OnboardingProviderDraft,
        modelId: String,
    ): OnboardingValidationResult

    /** Commits a previously validated provider/model configuration so the model can be used by the next onboarding step. */
    suspend fun finish(
        draft: OnboardingProviderDraft,
        model: ProviderModel,
        validationFingerprint: String,
    )

    /** Sends a natural-language creation request to the configured main model and returns the refreshed inventory. */
    suspend fun createAgent(description: String): OnboardingAgentCreationResult

    /** Marks onboarding completed after the optional sub-agent creation step. */
    fun complete()
}
