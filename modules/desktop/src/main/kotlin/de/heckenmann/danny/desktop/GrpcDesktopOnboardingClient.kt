/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import de.heckenmann.danny.protocol.OnboardingAgent
import de.heckenmann.danny.protocol.OnboardingAgentCreationAvailability
import de.heckenmann.danny.protocol.OnboardingAgentCreationResult
import de.heckenmann.danny.protocol.OnboardingFinishRequest
import de.heckenmann.danny.protocol.OnboardingPort
import de.heckenmann.danny.protocol.OnboardingProviderDraft
import de.heckenmann.danny.protocol.OnboardingProviderProfile
import de.heckenmann.danny.protocol.OnboardingState
import de.heckenmann.danny.protocol.OnboardingValidateRequest
import de.heckenmann.danny.protocol.OnboardingValidationResult
import de.heckenmann.danny.protocol.ProviderModel
import de.heckenmann.danny.protocol.fromDesktopRpcFailure
import de.heckenmann.danny.protocol.v1.DesktopOnboardingServiceGrpc
import de.heckenmann.danny.protocol.v1.DesktopOnboardingValue
import io.grpc.Channel
import kotlinx.serialization.json.Json
import java.util.concurrent.TimeUnit

/** Client-only first-run and provider validation operations. */
internal class GrpcDesktopOnboardingClient(
    channel: Channel,
) : OnboardingPort {
    private val blocking = DesktopOnboardingServiceGrpc.newBlockingStub(channel)
    private val future = DesktopOnboardingServiceGrpc.newFutureStub(channel)
    private val empty = DesktopOnboardingValue.getDefaultInstance()

    override fun state(): OnboardingState = Json.decodeFromString(call { it.state(empty).json })

    override fun providers(): List<OnboardingProviderProfile> = Json.decodeFromString(call { it.providers(empty).json })

    override fun agents(): List<OnboardingAgent> = Json.decodeFromString(call { it.agents(empty).json })

    override fun agentCreationAvailability(): OnboardingAgentCreationAvailability =
        Json.decodeFromString(call { it.agentCreationAvailability(empty).json })

    override fun dismiss(): Unit = Json.decodeFromString(call { it.dismiss(empty).json })

    override suspend fun discoverModels(draft: OnboardingProviderDraft): List<ProviderModel> =
        Json.decodeFromString(future.discoverModels(payload(draft)).awaitRpc().json)

    override suspend fun validate(
        draft: OnboardingProviderDraft,
        modelId: String,
    ): OnboardingValidationResult =
        Json.decodeFromString(future.validate(payload(OnboardingValidateRequest(draft, modelId))).awaitRpc().json)

    override suspend fun finish(
        draft: OnboardingProviderDraft,
        model: ProviderModel,
        validationFingerprint: String,
    ): Unit = Json.decodeFromString(future.finish(payload(OnboardingFinishRequest(draft, model, validationFingerprint))).awaitRpc().json)

    override suspend fun createAgent(description: String): OnboardingAgentCreationResult =
        Json.decodeFromString(future.createAgent(payload(description)).awaitRpc().json)

    override fun complete(): Unit = Json.decodeFromString(call { it.complete(empty).json })

    private inline fun <reified T> payload(value: T): DesktopOnboardingValue =
        DesktopOnboardingValue.newBuilder().setJson(Json.encodeToString(value)).build()

    private fun <T> call(block: (DesktopOnboardingServiceGrpc.DesktopOnboardingServiceBlockingStub) -> T): T =
        try {
            block(blocking.withDeadlineAfter(30, TimeUnit.SECONDS))
        } catch (failure: Exception) {
            throw failure.fromDesktopRpcFailure()
        }
}
