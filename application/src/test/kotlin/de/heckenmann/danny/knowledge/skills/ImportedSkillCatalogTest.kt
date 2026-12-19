/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import de.heckenmann.danny.knowledge.R2dbcSkillStore
import de.heckenmann.danny.knowledge.SkillCreateResult
import de.heckenmann.danny.knowledge.SkillDeleteResult
import de.heckenmann.danny.knowledge.SkillUpdateResult
import de.heckenmann.danny.workspace.WorkspaceFilePaths
import io.r2dbc.spi.ConnectionFactories
import org.h2.tools.RunScript
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.dao.DuplicateKeyException
import org.springframework.r2dbc.connection.R2dbcTransactionManager
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.transaction.reactive.TransactionalOperator
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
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
        withCatalog { catalog, _, _, _ ->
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
        withCatalog { catalog, db, _, _ ->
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
        withCatalog { catalog, _, store, _ ->
            val native = assertIs<SkillCreateResult.Created>(store.createSkill("Note", "Keep this native text")).skill
            assertEquals("Keep this native text", native.content)
            assertEquals(native, store.getSkill(native.id))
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
            assertEquals(1L, store.readSkill(id) { false }?.readCount)
            assertIs<SkillUpdateResult.Conflict>(store.updateSkill(id, 1, "attempt", "replacement"))
            assertIs<SkillDeleteResult.Conflict>(store.deleteSkill(id, 1))
            Files.delete(workspace.resolve(bundle.workspaceRelativePath).resolve("SKILL.md"))
            assertFailsWith<IllegalArgumentException> { store.readSkill(id) { false } }
            assertEquals(1L, store.searchSkills("metadata", 25).single().readCount)
        }

    @Test
    fun `confirmed import keeps the active revision across conflicts and replaces only the expected version`() =
        withCatalog { _, _, store, imports ->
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
        withCatalog { catalog, _, _, imports ->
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
        withCatalog { _, _, store, imports ->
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

    private fun withCatalog(test: (ImportedSkillCatalog, java.sql.Connection, R2dbcSkillStore, AgentSkillImportService) -> Unit) {
        val database = "imported_skill_${UUID.randomUUID().toString().replace("-", "")}"
        DriverManager.getConnection("jdbc:h2:mem:$database").use { db ->
            listOf("V1__initial_h2_schema.sql", "V9__imported_skill_bundle_revisions.sql").forEach { file ->
                requireNotNull(javaClass.getResourceAsStream("/db/migration-h2/$file")).bufferedReader().use { RunScript.execute(db, it) }
            }
            db.createStatement().use { sql ->
                sql.executeUpdate(
                    """
                    INSERT INTO skills (id, title, content, content_fingerprint, created_at, updated_at)
                    VALUES ('native', 'sample', 'Native instructions', 'native-fingerprint', '2026-01-01', '2026-01-01')
                    """.trimIndent(),
                )
            }
            val factory = ConnectionFactories.get("r2dbc:h2:mem:///$database")
            val client = DatabaseClient.create(factory)
            val store = R2dbcSkillStore(client, TransactionalOperator.create(R2dbcTransactionManager(factory)), serverDataRoot)
            test(ImportedSkillCatalog(client), db, store, AgentSkillImportService(client, serverDataRoot))
        }
    }
}
