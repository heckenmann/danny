/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge.skills

import de.heckenmann.danny.knowledge.R2dbcSkillStore
import io.r2dbc.spi.ConnectionFactories
import io.r2dbc.spi.ConnectionFactoryOptions
import org.h2.tools.RunScript
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.r2dbc.connection.R2dbcTransactionManager
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.transaction.reactive.TransactionalOperator
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Exercises a fresh file-backed catalog and managed bundle after removing the source. */
class SkillBundleOfflineRestartTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `a copied bundle survives a fresh database connection without the source`() {
        val database = root.resolve("offline")
        initialize(database)
        val source = root.resolve("workspace/original/sample")
        val sentinel = root.resolve("script-executed")
        val instructions = "---\nname: sample\ndescription: Offline diagram helper\n---\nRead references/spec.txt."
        val script = "#!/bin/sh\ntouch '$sentinel'\n"
        Files.createDirectories(source.resolve("references"))
        Files.createDirectories(source.resolve("scripts"))
        Files.createDirectories(source.resolve("assets/nested"))
        Files.writeString(source.resolve("SKILL.md"), instructions)
        Files.writeString(source.resolve("references/spec.txt"), "Offline reference")
        Files.writeString(source.resolve("scripts/task.sh"), script)
        Files.writeString(source.resolve("assets/nested/template.txt"), "A template")
        val id = withDatabase(database) { _, service -> service.importFromWorkspace("original/sample", {}, { false }) }

        assertTrue(source.toFile().deleteRecursively())
        assertFalse(Files.exists(source))
        withDatabase(database) { store, reopened ->
            assertEquals(id, store.searchSkills("diagram", 10).single().id)
            assertEquals("Read references/spec.txt.", store.getSkill(id)?.content)
            assertEquals("Offline reference", reopened.readTextResource(id, "references/spec.txt")?.text)
            assertEquals("A template", reopened.readTextResource(id, "assets/nested/template.txt")?.text)
            assertEquals(script, reopened.readTextResource(id, "scripts/task.sh")?.text)
        }
        assertFalse(Files.exists(sentinel))
    }

    private fun initialize(database: Path) {
        DriverManager.getConnection("jdbc:h2:file:$database", "sa", "").use { connection ->
            listOf("V1__initial_h2_schema.sql", "V9__imported_skill_bundle_revisions.sql").forEach { file ->
                requireNotNull(javaClass.getResourceAsStream("/db/migration-h2/$file")).bufferedReader().use {
                    RunScript.execute(connection, it)
                }
            }
        }
    }

    private fun <T> withDatabase(
        database: Path,
        action: (R2dbcSkillStore, AgentSkillImportService) -> T,
    ): T {
        val options =
            ConnectionFactoryOptions
                .builder()
                .option(ConnectionFactoryOptions.DRIVER, "h2")
                .option(ConnectionFactoryOptions.PROTOCOL, "file")
                .option(ConnectionFactoryOptions.DATABASE, database.toString())
                .option(ConnectionFactoryOptions.USER, "sa")
                .option(ConnectionFactoryOptions.PASSWORD, "")
                .build()
        val factory = ConnectionFactories.get(options)
        val client = DatabaseClient.create(factory)
        val store = R2dbcSkillStore(client, TransactionalOperator.create(R2dbcTransactionManager(factory)), root)
        return action(store, AgentSkillImportService(client, root))
    }
}
