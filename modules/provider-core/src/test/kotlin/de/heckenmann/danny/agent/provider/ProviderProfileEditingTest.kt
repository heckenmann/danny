/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.provider

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

/** Catalog editing is conditional on persisted profiles, never on a UI copy of the active model. */
class ProviderProfileEditingTest {
    @Test
    fun `saving a first profile from Settings initializes the active selection`() {
        val catalog = catalog(legacy = false)
        val model = ProviderModelConfig("first-model")
        val first =
            ProviderProfile("first", "First provider", ProviderAdapter.CODEX_CLI, "", defaultModel = model.id, models = listOf(model))

        val result = catalog.replaceProfiles(listOf(first), emptyList())

        val saved = catalog.listProviders().single()
        assertNotEquals(first.id, saved.id)
        assertEquals(first.copy(id = saved.id), saved)
        assertEquals(saved.id, catalog.activeProviderId())
        assertEquals(model.id, catalog.activeModelId())
        assertEquals(ProviderConfiguration(listOf(saved), saved.id, model.id), result)
    }

    @Test
    fun `same display names get distinct IDs and edits retain them`() {
        val catalog = catalog(legacy = false)
        val draft = ProviderProfile("draft-a", "Shared name", ProviderAdapter.CODEX_CLI, "")
        val other = draft.copy(id = "draft-b")

        catalog.replaceProfiles(listOf(draft, other), emptyList())

        val persisted = catalog.listProviders()
        val ids = persisted.map { it.id }.toSet()
        assertEquals(2, ids.size)
        assertEquals(emptySet(), ids.intersect(setOf(draft.id, other.id)))
        assertEquals(listOf("Shared name", "Shared name"), persisted.map { it.name })

        catalog.replaceProfiles(persisted.map { it.copy(name = "Renamed") }, persisted)

        assertEquals(ids, catalog.listProviders().map { it.id }.toSet())
    }

    @Test fun `saving profile drafts retains a concurrently changed active selection`() {
        val catalog = catalog()
        val profiles = catalog.listProviders()
        catalog.setActiveProvider("openai")
        val currentModel = catalog.activeModelId()
        catalog.replaceProfiles(profiles.map { it.copy(name = "Edited ${it.name}") }, profiles)
        assertEquals("openai", catalog.activeProviderId())
        assertEquals(currentModel, catalog.activeModelId())
        assertEquals(true, catalog.listProviders().all { it.name.startsWith("Edited") })
    }

    @Test fun `stale profile drafts fail without erasing another catalog edit`() {
        val catalog = catalog()
        val baseline = catalog.listProviders()
        catalog.saveProvider(baseline.first().copy(name = "Updated elsewhere"))
        assertFailsWith<IllegalStateException> { catalog.replaceProfiles(baseline, baseline) }
        assertEquals("Updated elsewhere", catalog.getProvider(baseline.first().id)?.name)
    }

    @Test fun `removing or disabling the active provider requires an explicit model switch first`() {
        val catalog = catalog()
        val profiles = catalog.listProviders()
        assertFailsWith<IllegalArgumentException> {
            catalog.replaceProfiles(
                profiles.filterNot { it.id == catalog.activeProviderId() },
                profiles,
            )
        }
        assertEquals(profiles, catalog.listProviders())
    }

    @Test fun `an unavailable assignment does not prevent provider edits and can be cleared`() {
        val catalog = catalog()
        val provider = catalog.getProvider("ollama")!!
        catalog.saveProvider(provider.copy(models = listOf(ProviderModelConfig("vision", capabilities = setOf("vision")))))
        assertEquals("ollama" to "vision", catalog.taskModelAssignment(ModelCapability.VISION))
        catalog.updateDiscoveredModels("ollama", emptyList())
        val baseline = catalog.listProviders()
        catalog.replaceProfiles(baseline.map { it.copy(name = "Updated ${it.name}") }, baseline)
        val assignments = catalog.taskModelAssignments()
        catalog.replaceTaskModelAssignments(assignments - "VISION", assignments)
        assertEquals(null, catalog.taskModelAssignment(ModelCapability.VISION))
    }

    @Test fun `image generation gets an independent automatic model and preserves a manual selection`() {
        val catalog = catalog()
        val provider = catalog.getProvider("ollama")!!
        val first = ProviderModelConfig("image-a", capabilities = setOf("image_generation"))
        val second = ProviderModelConfig("image-b", capabilities = setOf("image_generation"))
        catalog.saveProvider(provider.copy(models = listOf(first, second)))

        assertEquals("ollama" to "image-a", catalog.taskModelAssignment(ModelCapability.IMAGE_GENERATION))
        val baseline = catalog.taskModelAssignments()
        catalog.replaceTaskModelAssignments(baseline + ("IMAGE_GENERATION" to ("ollama" to "image-b")), baseline)
        catalog.saveProvider(provider.copy(models = listOf(first, second), defaultModel = first.id))

        assertEquals("ollama" to "image-b", catalog.taskModelAssignment(ModelCapability.IMAGE_GENERATION))
    }

    @Test
    fun `late initial discovery does not overwrite edited or populated profiles`() {
        val catalog = catalog(legacy = false)
        val draft = ProviderProfile("draft", "New", ProviderAdapter.OPENAI_COMPATIBLE, "https://example.invalid")
        val empty = catalog.replaceProfiles(listOf(draft), emptyList()).providers.single()

        val changed = empty.copy(baseUrl = "https://new.example.invalid")
        catalog.replaceProfiles(listOf(changed), listOf(empty))
        catalog.populateEmptyModelCatalog(empty, listOf(ProviderModelConfig("stale")))
        assertEquals(changed, catalog.getProvider(empty.id))

        catalog.updateDiscoveredModelConfigs(empty.id, listOf(ProviderModelConfig("manual")))
        catalog.populateEmptyModelCatalog(changed, listOf(ProviderModelConfig("stale")))
        assertEquals(listOf("manual"), catalog.getProvider(empty.id)?.models?.map(ProviderModelConfig::id))
    }

    private fun catalog(legacy: Boolean = true): ProviderCatalogService =
        ProviderCatalogService(
            object : ProviderPreferenceStore {
                private val values = mutableMapOf<String, String>().apply { if (legacy) put("llm.provider", "ollama") }

                override fun getPreference(key: String): String? = values[key]

                override fun setPreference(
                    key: String,
                    value: String,
                ) {
                    values[key] = value
                }
            },
            DefaultProviderRuntimeConfig(),
        )
}
