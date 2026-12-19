package de.heckenmann.danny.agent.provider

/** The provider-qualified active model and its safe display labels. */
data class ActiveModelDisplay(
    val providerId: String,
    val modelId: String,
    val providerName: String,
    val modelName: String,
) {
    internal val key: Pair<String, String> get() = providerId to modelId
}
