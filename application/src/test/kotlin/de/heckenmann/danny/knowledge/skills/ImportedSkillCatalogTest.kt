package de.heckenmann.danny.knowledge.skills

import io.r2dbc.spi.ConnectionFactories
import org.h2.tools.RunScript
import org.junit.jupiter.api.Test
import org.springframework.dao.DuplicateKeyException
import org.springframework.r2dbc.core.DatabaseClient
import java.sql.DriverManager
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exercises the R2DBC catalog against a real H2 schema. */
class ImportedSkillCatalogTest {
    @Test
    fun `replacement preserves the stable ID and rejects stale versions and a different name`() =
        withCatalog { catalog, _ ->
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
        withCatalog { catalog, db ->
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

    private fun bundle(
        description: String,
        name: String = "sample",
    ): StoredAgentSkillBundle =
        StoredAgentSkillBundle(
            "skills/.revisions/bundle-${UUID.randomUUID()}",
            AgentSkillManifest(name, description, "Only ever stored in the bundle."),
        )

    private fun withCatalog(test: (ImportedSkillCatalog, java.sql.Connection) -> Unit) {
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
            val client = DatabaseClient.create(ConnectionFactories.get("r2dbc:h2:mem:///$database"))
            test(ImportedSkillCatalog(client), db)
        }
    }
}
