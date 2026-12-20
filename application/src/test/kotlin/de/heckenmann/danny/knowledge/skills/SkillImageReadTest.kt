/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import de.heckenmann.danny.agent.tools.ManagedImageAnalysis
import de.heckenmann.danny.agent.tools.SkillToolPortAdapter
import de.heckenmann.danny.agent.tools.SkillsTool
import de.heckenmann.danny.agent.tools.api.ToolImageAnalysis
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import reactor.core.publisher.Mono
import java.nio.file.Path
import java.util.Base64
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Covers image handoff through the model tool without a provider network call. */
class SkillImageReadTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `imported image goes to vision as bytes and never appears encoded in tool results`() =
        withImportedSkillCatalog(root) { _, _, store, imports ->
            val png =
                Base64.getDecoder().decode(
                    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aRGsAAAAASUVORK5CYII=",
                )
            val id =
                imports.importConfirmed(
                    "sample",
                    listOf(
                        AgentSkillBundleEntry(
                            "SKILL.md",
                            "---\nname: sample\ndescription: Diagram\n---\nRead the diagram.".encodeToByteArray(),
                        ),
                        AgentSkillBundleEntry("assets/diagram.png", png),
                        AgentSkillBundleEntry("assets/not-image.png", byteArrayOf(0, -1)),
                    ),
                )
            var calls = 0
            val vision =
                ManagedImageAnalysis { bytes, prompt, agentId ->
                    calls++
                    assertContentEquals(png, bytes)
                    assertEquals("Describe the diagram", prompt)
                    assertEquals("expert-test", agentId)
                    Mono.just(ToolImageAnalysis("vision-test", "A small diagram."))
                }
            val tool = SkillsTool(SkillToolPortAdapter(store, imports, vision))

            fun analyze(path: String) =
                tool.execute(
                    """{"action":"readResource","id":"$id","resourcePath":"$path","imagePrompt":"Describe the diagram"}""",
                    mapOf("agentId" to "expert-test"),
                )

            val response = analyze("assets/diagram.png")
            assertTrue(response.success, response.error)
            val data = assertNotNull(response.data).jsonObject
            assertEquals("A small diagram.", data.getValue("content").jsonPrimitive.content)
            assertEquals("vision-test", data.getValue("model").jsonPrimitive.content)
            assertFalse(data.containsKey("base64"))
            assertFalse(analyze("../diagram.png").success)
            assertFalse(analyze("assets/not-image.png").success)
            assertEquals(1, calls)
        }
}
