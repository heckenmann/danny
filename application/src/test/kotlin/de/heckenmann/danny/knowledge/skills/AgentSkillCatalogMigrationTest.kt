/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import org.h2.tools.RunScript
import org.junit.jupiter.api.Test
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exercises the bundled skill migration against an existing H2 catalog. */
class AgentSkillCatalogMigrationTest {
    @Test
    fun `preserves existing native skills and rejects incomplete or duplicate bundle references`() {
        DriverManager.getConnection("jdbc:h2:mem:skill-bundle-migration").use { db ->
            runMigration(db, "V1__initial_h2_schema.sql")
            db.createStatement().use { sql ->
                sql.executeUpdate(
                    """
                    INSERT INTO skills (id, title, content, content_fingerprint, created_at, updated_at)
                    VALUES ('native', 'Native skill', 'Original content', 'native-fingerprint', '2026-01-01', '2026-01-01')
                    """.trimIndent(),
                )
            }
            runMigration(db, "V9__imported_skill_bundle_revisions.sql")

            db.createStatement().use { sql ->
                sql.executeQuery("SELECT content, imported_bundle_path FROM skills WHERE id = 'native'").use { rows ->
                    assertTrue(rows.next())
                    assertEquals("Original content", rows.getString("content"))
                    assertNull(rows.getString("imported_bundle_path"))
                }
            }

            assertEquals(1, insertBundle(db, "one", "sample", "skills/.revisions/bundle-one", "Searchable", ""))
            assertFailsWith<SQLException> { insertBundle(db, "two", "sample", "skills/.revisions/bundle-two", "Searchable", "") }
            assertFailsWith<SQLException> { insertBundle(db, "two", "other", "skills/.revisions/bundle-one", "Searchable", "") }
            assertFailsWith<SQLException> { insertBundle(db, "two", "other", null, "Searchable", "") }
            assertFailsWith<SQLException> { insertBundle(db, "two", "other", "skills/.revisions/bundle-two", "Searchable", "Copied") }
        }
    }

    private fun runMigration(
        db: Connection,
        file: String,
    ) {
        requireNotNull(javaClass.getResourceAsStream("/db/migration-h2/$file")).bufferedReader().use { RunScript.execute(db, it) }
    }

    private fun insertBundle(
        db: Connection,
        id: String,
        name: String,
        path: String?,
        description: String,
        content: String,
    ): Int =
        db
            .prepareStatement(
                """
                INSERT INTO skills (
                    id, title, content, content_fingerprint, created_at, updated_at,
                    imported_bundle_name, imported_bundle_path, imported_bundle_description
                )
                VALUES (?, ?, ?, ?, '2026-01-01', '2026-01-01', ?, ?, ?)
                """.trimIndent(),
            ).use { sql ->
                sql.setString(1, id)
                sql.setString(2, name)
                sql.setString(3, content)
                sql.setString(4, "fingerprint-$id")
                sql.setString(5, name)
                sql.setString(6, path)
                sql.setString(7, description)
                sql.executeUpdate()
            }
}
