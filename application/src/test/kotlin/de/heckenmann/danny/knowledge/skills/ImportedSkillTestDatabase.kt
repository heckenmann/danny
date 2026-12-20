/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import de.heckenmann.danny.knowledge.R2dbcSkillStore
import io.r2dbc.spi.ConnectionFactories
import org.h2.tools.RunScript
import org.springframework.r2dbc.connection.R2dbcTransactionManager
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.transaction.reactive.TransactionalOperator
import java.nio.file.Path
import java.sql.DriverManager
import java.util.UUID

/** Creates the real H2 catalog with one deliberately separate native skill row. */
internal fun withImportedSkillCatalog(
    serverDataRoot: Path,
    test: (ImportedSkillCatalog, java.sql.Connection, R2dbcSkillStore, AgentSkillImportService) -> Unit,
) {
    val database = "imported_skill_${UUID.randomUUID().toString().replace("-", "")}"
    DriverManager.getConnection("jdbc:h2:mem:$database").use { db ->
        listOf("V1__initial_h2_schema.sql", "V9__imported_skill_bundle_revisions.sql").forEach { file ->
            requireNotNull(ImportedSkillCatalogTest::class.java.getResourceAsStream("/db/migration-h2/$file")).bufferedReader().use {
                RunScript.execute(db, it)
            }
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
