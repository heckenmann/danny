/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
import de.heckenmann.danny.workspace.WorkspaceFileService
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NativeTableImportsTest {
    @TempDir
    lateinit var root: Path

    private val source = TableDocument("Source", listOf(TableColumn("Label")), listOf(listOf("Grüße")))

    @Test
    fun `native transfer previews without creating and confirms into the real managed store`() {
        withImports { imports, tables ->
            val bytes = TableDocumentCodec.encode(source)
            val upload = imports.begin("owner", bytes.size.toLong())
            imports.append("owner", upload, 0, bytes)
            val preview = imports.finish("owner", upload, null)
            assertEquals(listOf(listOf("Grüße")), imports.inspect("owner", preview).cells)
            assertEquals(emptyList(), tables.list())

            val created = imports.confirm("owner", preview, "Imported")
            assertEquals(source.copy(name = "Imported"), tables.get(created.id))
            assertEquals(listOf(created.id), tables.list().map { it.id })
        }
    }

    @Test
    fun `managed imports neither mutate the source nor accept a revoked or stale preview`() {
        withImports { imports, tables ->
            val original = tables.create(source)
            val stale = imports.previewManaged("owner", original.id) {}
            val current = tables.snapshot(original.id)
            tables.update(original.id, current.revision, listOf(WorkspaceTableCellInput(0, 0, "edit")))
            assertFailsWith<StaleWorkspaceTableException> { imports.inspect("owner", stale) }
            assertFailsWith<StaleWorkspaceTableException> { imports.confirm("owner", stale, "Stale") }

            var allowed = true
            val revoked = imports.previewManaged("owner", original.id) { check(allowed) }
            allowed = false
            assertFailsWith<IllegalStateException> { imports.inspect("owner", revoked) }
            assertFailsWith<IllegalStateException> { imports.confirm("owner", revoked, "Revoked") }
            assertEquals(listOf(original.id), tables.list().map { it.id })
            assertEquals(listOf(listOf("edit")), tables.get(original.id).rows)
        }
    }

    @Test
    fun `workbook sheet selection rotates the lease and confirms only the selected sheet`() {
        withImports { imports, tables ->
            val bytes = checkNotNull(javaClass.getResourceAsStream("/fixtures/ods/inventory.ods")).use { it.readBytes() }
            val upload = imports.begin("owner", bytes.size.toLong())
            imports.append("owner", upload, 0, bytes)
            val first = imports.finish("owner", upload, null)
            val initial = checkNotNull(imports.inspect("owner", first).sheets)
            assertEquals(listOf("Inventory", "Reference"), initial.names)
            assertEquals("Inventory", initial.selected)
            assertTrue(initial.warnings.any { it.contains("not calculated") })
            assertFailsWith<IllegalStateException> { imports.selectSheet("other", first, "Reference") }
            assertFailsWith<IllegalArgumentException> { imports.selectSheet("owner", first, "Missing") }
            assertEquals(emptyList(), tables.list())

            val selected = imports.selectSheet("owner", first, "Reference")
            assertEquals(listOf(listOf("Keep this sheet")), imports.inspect("owner", selected).cells)
            assertFailsWith<IllegalStateException> { imports.confirm("owner", first, "Wrong sheet") }
            assertEquals(emptyList(), tables.list())
            val created = imports.confirm("owner", selected, "Copy")
            assertEquals(listOf(listOf("Keep this sheet")), tables.get(created.id).rows)
            assertFailsWith<IllegalStateException> { imports.confirm("owner", selected, "Replay") }
        }
    }

    private fun withImports(exercise: (NativeTableImports, WorkspaceTableService) -> Unit) {
        val databasePath = root.resolve("tables.db").toString()
        KnowledgeDbTestFactory.create(databasePath).use { database ->
            val tables = WorkspaceTableService(WorkspaceFileService(database.workspaceFileStore, databasePath))
            NativeTableImports(root, tables).use { exercise(it, tables) }
        }
    }
}
