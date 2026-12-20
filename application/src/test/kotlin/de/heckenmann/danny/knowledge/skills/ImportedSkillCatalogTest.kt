/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import de.heckenmann.danny.agent.tools.SkillToolPortAdapter
import de.heckenmann.danny.agent.tools.SkillsTool
import de.heckenmann.danny.knowledge.SkillCreateResult
import de.heckenmann.danny.knowledge.SkillDeleteResult
import de.heckenmann.danny.knowledge.SkillUpdateResult
import de.heckenmann.danny.protocol.toSearchResult
import de.heckenmann.danny.protocol.toWire
import de.heckenmann.danny.server.SpringSkillPort
import de.heckenmann.danny.workspace.WorkspaceFilePaths
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.dao.DuplicateKeyException
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exercises the R2DBC catalog against a real H2 schema. */
class ImportedSkillCatalogTest {
    @TempDir
    lateinit var serverDataRoot: Path

    @Test
    fun `replacement preserves the stable ID and rejects stale versions and a different name`() =
        withImportedSkillCatalog(serverDataRoot) { catalog, _, _, _ ->
            val first = bundle("original")
            val id = requireNotNull(catalog.insert(first).block())
            assertEquals(ImportedSkillReference("sample", first.workspaceRelativePath, 1), catalog.find(id).block())

            val next = bundle("new")
            assertFalse(requireNotNull(catalog.replace(id, 1, first).block()))
            assertFalse(requireNotNull(catalog.replace(id, 1, bundle("other", "different-name")).block()))
            assertTrue(requireNotNull(catalog.replace(id, 1, next).block()))
            assertFalse(requireNotNull(catalog.replace(id, 1, bundle("stale")).block()))
            assertEquals(ImportedSkillReference("sample", next.workspaceRelativePath, 2), catalog.find(id).block())
        }

    @Test
    fun `duplicates preserve the original and native records cannot be replaced`() =
        withImportedSkillCatalog(serverDataRoot) { catalog, db, _, _ ->
            val first = bundle("original")
            val id = requireNotNull(catalog.insert(first).block())
            assertFailsWith<DuplicateKeyException> { catalog.insert(bundle("duplicate name")).block() }
            assertFailsWith<DuplicateKeyException> {
                catalog.insert(first.copy(manifest = first.manifest.copy(name = "other-name"))).block()
            }
            assertEquals(ImportedSkillReference("sample", first.workspaceRelativePath, 1), catalog.find(id).block())
            assertNull(catalog.find("native").block())
            assertFalse(requireNotNull(catalog.replace("native", 1, bundle("replacement", "sample")).block()))
            db.createStatement().use { sql ->
                sql.executeQuery("SELECT content FROM skills WHERE id = 'native'").use { rows ->
                    assertTrue(rows.next())
                    assertEquals("Native instructions", rows.getString("content"))
                }
            }
        }

    @Test
    fun `search finds metadata and reads load only the active SKILL file`() =
        withImportedSkillCatalog(serverDataRoot) { catalog, _, store, _ ->
            val native = assertIs<SkillCreateResult.Created>(store.createSkill("Note", "Keep this native text")).skill
            assertEquals("Keep this native text", native.content)
            assertEquals(native, store.getSkill(native.id))
            assertFalse(
                requireNotNull(SpringSkillPort(store).get(native.id))
                    .summary
                    .toWire()
                    .toSearchResult()
                    .imported,
            )
            assertEquals(native.id, store.searchSkills("native text", 25).single().id)
            val workspace = WorkspaceFilePaths.workspaceRoot(serverDataRoot)
            val storage = AgentSkillBundleStorage(workspace)
            val bundle =
                storage.store(
                    "imported",
                    listOf(
                        AgentSkillBundleEntry(
                            "SKILL.md",
                            "---\nname: imported\ndescription: 100% metadata\n---\nPrivate instructions".encodeToByteArray(),
                        ),
                    ),
                )
            val id = requireNotNull(catalog.insert(bundle).block())
            assertEquals(id, store.searchSkills("100%", 25).single().id)
            assertEquals("100% metadata", store.searchSkills("metadata", 25).single().snippet)
            assertTrue(store.searchSkills("Private instructions", 25).isEmpty())
            assertEquals("Private instructions", store.getSkill(id)?.content)
            val presentation = SpringSkillPort(store)
            assertTrue(
                requireNotNull(presentation.get(id))
                    .summary
                    .toWire()
                    .toSearchResult()
                    .imported,
            )
            assertTrue(
                presentation
                    .search("metadata", 25)
                    .single()
                    .toWire()
                    .toSearchResult()
                    .imported,
            )
            assertEquals(1L, store.readSkill(id) { false }?.readCount)
            assertIs<SkillUpdateResult.Conflict>(store.updateSkill(id, 1, "attempt", "replacement"))
            assertIs<SkillDeleteResult.Conflict>(store.deleteSkill(id, 1))
            Files.delete(workspace.resolve(bundle.workspaceRelativePath).resolve("SKILL.md"))
            assertFailsWith<IllegalArgumentException> { store.readSkill(id) { false } }
            assertEquals(1L, store.searchSkills("metadata", 25).single().readCount)
        }

    @Test
    fun `confirmed import keeps the active revision across conflicts and replaces only the expected version`() =
        withImportedSkillCatalog(serverDataRoot) { _, _, store, imports ->
            val entries = importEntries("Original")
            val workspace = serverDataRoot.resolve("workspace")
            val revisions = workspace.resolve("skills/.revisions")
            assertEquals(AgentSkillImportPreview("sample", "Original"), imports.preview("sample", entries))
            assertFalse(Files.exists(workspace))

            val id = imports.importConfirmed("sample", entries)
            assertEquals("Original instructions", store.getSkill(id)?.content)
            assertFailsWith<IllegalArgumentException> { imports.importConfirmed("sample", importEntries("Duplicate")) }
            assertFailsWith<IllegalArgumentException> {
                imports.importConfirmed("sample", importEntries("Stale"), AgentSkillImportReplacement(id, 10))
            }
            assertEquals(1L, Files.list(revisions).use { it.count() })
            assertEquals("Original instructions", store.getSkill(id)?.content)

            assertEquals(id, imports.importConfirmed("sample", importEntries("Updated"), AgentSkillImportReplacement(id, 1)))
            assertEquals("Updated instructions", store.getSkill(id)?.content)
            assertEquals(2L, store.getSkill(id)?.revision)
            assertEquals(listOf(id), store.searchSkills("Updated", 25).map { it.id })
            assertTrue(store.searchSkills("Original", 25).isEmpty())
            assertEquals(2L, Files.list(revisions).use { it.count() })
        }

    @Test
    fun `resources resolve only through an imported ID and follow the active revision`() =
        withImportedSkillCatalog(serverDataRoot) { catalog, _, _, imports ->
            val resource = "references/note.txt"

            fun entries(text: String): List<AgentSkillBundleEntry> =
                importEntries(text) + AgentSkillBundleEntry(resource, text.encodeToByteArray())

            val id = imports.importConfirmed("sample", entries("First"))
            val workspace = WorkspaceFilePaths.workspaceRoot(serverDataRoot)
            val first = requireNotNull(catalog.readActiveResource(id, resource, workspace).block())
            assertEquals(1L, first.revision)
            assertEquals("First", first.bytes.decodeToString())
            assertNull(catalog.readActiveResource("native", resource, workspace).block())
            assertFailsWith<IllegalArgumentException> { catalog.readActiveResource(id, "../note.txt", workspace).block() }

            imports.importConfirmed("sample", entries("Second"), AgentSkillImportReplacement(id, 1))
            val current = requireNotNull(catalog.readActiveResource(id, resource, workspace).block())
            assertEquals(2L, current.revision)
            assertEquals("Second", current.bytes.decodeToString())
        }

    @Test
    fun `preview and confirmation are bound to identical snapshot contents and current revision`() =
        withImportedSkillCatalog(serverDataRoot) { _, _, store, imports ->
            val originalEntries = importEntries("Original") + AgentSkillBundleEntry("empty-directory", null)
            val original = validateAgentSkillBundle("sample", originalEntries)
            val preview = imports.previewTransfer(original)
            assertFalse(Files.exists(serverDataRoot.resolve("workspace")))
            assertNull(preview.existingImport)
            val modified = validateAgentSkillBundle("sample", importEntries("Modified"))
            assertFailsWith<IllegalArgumentException> { imports.confirmTransfer(modified, preview.fingerprint, null) }
            assertFalse(Files.exists(serverDataRoot.resolve("workspace")))

            val reordered = validateAgentSkillBundle("sample", originalEntries.reversed())
            val id = imports.confirmTransfer(reordered, preview.fingerprint, null)
            val update = imports.previewTransfer(modified)
            val target = requireNotNull(update.existingImport)
            assertEquals(AgentSkillImportReplacement(id, 1), target)
            assertFailsWith<IllegalArgumentException> { imports.confirmTransfer(modified, update.fingerprint, null) }
            assertEquals(id, imports.confirmTransfer(modified, update.fingerprint, target))
            assertFailsWith<IllegalArgumentException> { imports.confirmTransfer(modified, update.fingerprint, target) }
            assertEquals(2L, store.getSkill(id)?.revision)
        }

    @Test
    fun `tool imports only with a workspace grant and never replaces an existing bundle`() =
        withImportedSkillCatalog(serverDataRoot) { catalog, db, store, imports ->
            val tool = SkillsTool(SkillToolPortAdapter(store, imports))
            val workspace = serverDataRoot.resolve("workspace")
            val source = workspace.resolve("incoming/sample")
            val input = """{"action":"importBundle","sourcePath":"incoming/sample"}"""
            val context = mapOf("enabledTools" to setOf("skills", "workspace:file"))
            val denied = tool.execute(input, mapOf("enabledTools" to setOf("skills")))
            assertFalse(denied.success)
            assertTrue(denied.error.orEmpty().startsWith("TOOL_ACCESS:"))
            assertFalse(Files.exists(workspace))

            Files.createDirectories(source.resolve("references"))
            Files.write(source.resolve("SKILL.md"), requireNotNull(importEntries("Initial").single().bytes))
            Files.writeString(source.resolve("references/note.txt"), "First")
            val result = tool.execute(input, context)
            assertTrue(result.success, result.error)
            val id = requireNotNull(result.data?.jsonObject?.get("id")).jsonPrimitive.content
            assertEquals(1L, store.getSkill(id)?.revision)
            db.createStatement().use { sql ->
                sql.executeQuery("SELECT content FROM skills WHERE id = 'native'").use { row ->
                    assertTrue(row.next())
                    assertEquals("Native instructions", row.getString(1))
                }
            }

            Files.writeString(source.resolve("references/note.txt"), "Second")
            assertFalse(tool.execute(input, context).success)
            val active = requireNotNull(catalog.readActiveResource(id, "references/note.txt", workspace).block())
            assertEquals(1L, active.revision)
            assertEquals("First", active.bytes.decodeToString())
        }

    @Test
    fun `tool reads only bounded text resources inside the active imported revision`() =
        withImportedSkillCatalog(serverDataRoot) { _, _, store, imports ->
            val tool = SkillsTool(SkillToolPortAdapter(store, imports))
            val resources =
                listOf(
                    AgentSkillBundleEntry("references/note.txt", "Example text".encodeToByteArray()),
                    AgentSkillBundleEntry("references/binary.dat", byteArrayOf(0, -1)),
                    AgentSkillBundleEntry("references/over-limit.txt", ByteArray(64 * 1024 + 1) { 65 }),
                )
            val skill = imports.importConfirmed("sample", importEntries("Example") + resources)

            fun read(
                path: String,
                id: String = skill,
            ) = tool.execute("""{"action":"readResource","id":"$id","resourcePath":"$path"}""")

            val result = read("references/note.txt")
            assertTrue(result.success, result.error)
            assertEquals(
                "Example text",
                result.data
                    ?.jsonObject
                    ?.get("content")
                    ?.jsonPrimitive
                    ?.content,
            )
            assertEquals(
                "1",
                result.data
                    ?.jsonObject
                    ?.get("revision")
                    ?.jsonPrimitive
                    ?.content,
            )
            assertFalse(read("../note.txt").success)
            assertFalse(read("references/binary.dat").success)
            assertFalse(read("references/over-limit.txt").success)
            assertFalse(read("references/note.txt", UUID.randomUUID().toString()).success)
        }

    private fun importEntries(description: String): List<AgentSkillBundleEntry> =
        listOf(
            AgentSkillBundleEntry(
                "SKILL.md",
                "---\nname: sample\ndescription: $description\n---\n$description instructions".encodeToByteArray(),
            ),
        )

    private fun bundle(
        description: String,
        name: String = "sample",
    ): StoredAgentSkillBundle =
        StoredAgentSkillBundle(
            "skills/.revisions/bundle-${UUID.randomUUID()}",
            AgentSkillManifest(name, description, "Only ever stored in the bundle."),
        )
}
