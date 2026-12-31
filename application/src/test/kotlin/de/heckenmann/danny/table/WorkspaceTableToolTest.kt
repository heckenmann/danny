/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
import de.heckenmann.danny.workspace.FakeWorkspaceFileStore
import de.heckenmann.danny.workspace.WorkspaceFileService
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Exercises the model-facing entry point over the real managed workspace file facade. */
internal class WorkspaceTableToolTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `list exposes the real filenames of duplicate worksheet titles`() {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), root)
        val tables = WorkspaceTableService(files)
        val tool = WorkspaceTableTool(tables)
        listOf("A", "B").forEach { tables.createOds(TableDocument("Budget", listOf(TableColumn("A")), listOf(listOf(it)))) }
        val entries = parseSuccess(tool, """{"action":"list"}""").getValue("tables").jsonArray.map { it.jsonObject }
        assertEquals(setOf("Budget.ods", "Budget-1.ods"), entries.map { it.getValue("fileName").jsonPrimitive.content }.toSet())
        assertEquals(listOf("Budget", "Budget"), entries.map { it.getValue("name").jsonPrimitive.content })
    }

    @Test
    fun `table list returns paged current metadata without cells and isolates corrupt files`() {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), root)
        val tables = WorkspaceTableService(files)
        val tool = WorkspaceTableTool(tables)
        val table =
            tables.create(TableDocument("Display name", listOf(TableColumn("Label")), listOf(listOf("Not metadata"))))
        val corrupt = files.createManagedFile("tables", "Broken.table", "not JSON".encodeToByteArray())
        repeat(10) { tables.create(TableDocument("Other $it", emptyList(), emptyList())) }

        // All entries remain discoverable across a page boundary, but cell text is never included.
        val first = parseSuccess(tool, """{"action":"list"}""")
        val offset = first.getValue("nextOffset").jsonPrimitive.int
        assertEquals(10, offset)
        val second = parseSuccess(tool, """{"action":"list","offset":$offset}""")
        assertFalse("nextOffset" in second)
        val entries = (first.getValue("tables").jsonArray + second.getValue("tables").jsonArray).map { it.jsonObject }
        assertEquals(12, entries.map { it.getValue("id") }.distinct().size)
        val metadata = entries.single { it.getValue("id").jsonPrimitive.content == table.id }
        assertEquals("Display name", metadata.getValue("name").jsonPrimitive.content)
        assertEquals(1, metadata.getValue("rowCount").jsonPrimitive.int)
        assertEquals(1, metadata.getValue("columnCount").jsonPrimitive.int)
        assertEquals(table.updatedAt.toString(), metadata.getValue("lastModified").jsonPrimitive.content)
        assertFalse("Not metadata" in metadata.toString())
        val broken = entries.single { it.getValue("id").jsonPrimitive.content == corrupt.id }
        assertTrue(broken.getValue("unavailable").jsonPrimitive.boolean)
    }

    @Test
    fun `whole-table deletion checks the current revision and leaves unrelated files intact`() {
        val databasePath = root.resolve("delete.db").toString()
        KnowledgeDbTestFactory.create(databasePath).use { database ->
            val files = WorkspaceFileService(database.workspaceFileStore, databasePath)
            val service = WorkspaceTableService(files)
            val table = service.create(TableDocument("Delete me", listOf(TableColumn("Label")), listOf(listOf("before"))))
            val before = service.snapshot(table.id)
            val saved = service.update(table.id, before.revision, listOf(WorkspaceTableCellInput(0, 0, "after")))
            val unrelated = files.createManagedFile("generated", "other.txt", "keep me".encodeToByteArray())

            // Confirmation obtained before an edit cannot delete the newly saved table.
            assertFailsWith<StaleWorkspaceTableException> { service.delete(table.id, before.revision) }
            assertEquals(listOf(listOf("after")), service.snapshot(table.id).document.rows)
            assertFailsWith<IllegalArgumentException> { service.delete(unrelated.id, saved) }
            assertTrue(Files.exists(files.workspaceRoot().resolve(unrelated.relativePath)))

            // An exact fresh confirmation removes both the stored bytes and the managed listing entry.
            val tool = WorkspaceTableTool(service)
            val stale = tool.execute("""{"action":"delete","id":"${table.id}","expectedRevision":"${before.revision}"}""")
            assertFalse(stale.success)
            assertContains(stale.error.orEmpty(), "WRITE_CONFLICT")
            val response = parseSuccess(tool, """{"action":"delete","id":"${table.id}","expectedRevision":"$saved"}""")
            assertTrue(response.getValue("deleted").jsonPrimitive.boolean)
            assertFalse(Files.exists(files.workspaceRoot().resolve(table.relativePath)))
            assertTrue(service.list().isEmpty())
        }
    }

    @Test
    fun `create persists a typed file and get can reopen it from another service instance`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, root)
        val tool = WorkspaceTableTool(WorkspaceTableService(files))
        val request =
            """{"action":"create","name":"Travel","columns":[{"name":"City","typeHint":"text"}],"rows":[{"cells":["Köln"]}]}"""

        // A repeated display name must not overwrite the original table's file.
        val first = parseSuccess(tool, request).getValue("id").jsonPrimitive.content
        val second = parseSuccess(tool, request).getValue("id").jsonPrimitive.content
        assertNotEquals(first, second)
        val record = files.requireFile(first, null)
        assertTrue(record.relativePath.startsWith("tables/"))
        assertTrue(record.relativePath.endsWith(".table"))
        assertEquals("application/vnd.danny.table+json", record.mimeType)
        assertEquals(record.sha256, files.hash(record))

        // Recreate the service and read the managed file, rather than a live table cache.
        val restarted = WorkspaceTableTool(WorkspaceTableService(WorkspaceFileService(store, root)))
        val document = parseSuccess(restarted, """{"action":"get","id":"$first"}""").getValue("table").jsonObject
        assertEquals(1, document.getValue("version").jsonPrimitive.int)
        assertEquals(
            "Köln",
            document
                .getValue("rows")
                .jsonArray
                .single()
                .jsonArray
                .single()
                .jsonPrimitive.content,
        )
        assertEquals(2, parseSuccess(restarted, """{"action":"list"}""").getValue("tables").jsonArray.size)
    }

    @Test
    fun `get pages valid rows and rejects files outside the table format`() {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), root)
        val service = WorkspaceTableService(files)
        val tool = WorkspaceTableTool(service)

        // Exercise the real read tool, including explicit continuation and file-scope validation.
        val record = service.create(TableDocument("Rows", listOf(TableColumn("Label")), List(52) { listOf(it.toString()) }))
        val page = parseSuccess(tool, """{"action":"get","id":"${record.id}"}""")
        assertEquals(50, page.getValue("nextOffset").jsonPrimitive.int)
        val remaining = parseSuccess(tool, """{"action":"get","id":"${record.id}","offset":50}""")
        assertEquals(
            2,
            remaining
                .getValue("table")
                .jsonObject
                .getValue("rows")
                .jsonArray.size,
        )
        assertFalse("nextOffset" in remaining)
        val unrelatedFile = files.createManagedFile("generated", "other.txt", "unrelated".encodeToByteArray())
        val result = tool.execute("""{"action":"get","id":"${unrelatedFile.id}"}""")
        assertFalse(result.success)
        assertTrue(result.content.isEmpty())
    }

    @Test
    fun `validation rejects invalid and oversized documents`() {
        val current = TableDocument("Test", listOf(TableColumn("Value")), listOf(listOf("text")))

        // Reading must reject a future version, and writing must reject malformed table shape.
        assertFailsWith<IllegalArgumentException> { TableDocumentCodec.encode(current.copy(version = 7)) }
        assertFailsWith<IllegalArgumentException> { TableDocumentCodec.encode(current.copy(rows = listOf(emptyList()))) }
        assertFailsWith<IllegalArgumentException> {
            TableDocumentCodec.encode(current.copy(columns = List(2) { TableColumn("Duplicate") }))
        }
        assertFailsWith<IllegalArgumentException> { TableDocumentCodec.decode(ByteArray(TableDocumentCodec.MAX_BYTES + 1)) }
    }

    @Test
    fun `export quotes spreadsheet formulas and preserves Markdown table structure`() {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), root)
        val service = WorkspaceTableService(files)
        val tool = WorkspaceTableTool(service)
        val record =
            service.create(
                TableDocument(
                    "Export",
                    listOf(TableColumn("Notes")),
                    listOf(listOf("  =1+1"), listOf("a|b\n<tag>"), listOf("say \"hi\"")),
                ),
            )

        // Verify the exact text delivered to the model, not an intermediate escape function.
        val csv = tool.execute("""{"action":"export","id":"${record.id}","format":"csv"}""")
        assertTrue(csv.success, csv.error)
        assertContains(csv.content, "\"'  =1+1\"\r\n")
        assertContains(csv.content, "\"say \"\"hi\"\"\"\r\n")
        val markdown = tool.execute("""{"action":"export","id":"${record.id}","format":"markdown"}""")
        assertTrue(markdown.success, markdown.error)
        assertContains(markdown.content, "| Notes |\n| --- |\n")
        assertContains(markdown.content, "| a\\|b<br>&lt;tag&gt; |\n")
    }

    @Test
    fun `create rejects a linked table directory`() {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), root)
        val outside = Files.createDirectory(root.resolve("outside"))
        val tablePath = files.workspaceRoot().resolve("tables")
        val created = runCatching { Files.createSymbolicLink(tablePath, outside) }.isSuccess
        assumeTrue(created, "This filesystem does not permit symbolic link creation.")

        // A linked tables folder must not route generated content outside the managed workspace.
        val tool = WorkspaceTableTool(WorkspaceTableService(files))
        assertFalse(tool.execute("""{"action":"create","name":"Unsafe"}""").success)
        Files.list(outside).use { entries -> assertEquals(0L, entries.count()) }
    }

    @Test
    fun `model cell updates preserve the managed record and reject stale edits`() {
        val databasePath = root.resolve("danny.db").toString()
        KnowledgeDbTestFactory.create(databasePath).use { database ->
            val files = WorkspaceFileService(database.workspaceFileStore, databasePath)
            val tables = WorkspaceTableService(files)
            val tool = WorkspaceTableTool(tables)
            val record = tables.create(TableDocument("Times", listOf(TableColumn("Slot")), listOf(listOf("one"), listOf("two"))))
            val id = record.id
            val get = """{"action":"get","id":"$id"}"""
            val original = parseSuccess(tool, get).getValue("revision").jsonPrimitive.content
            val update =
                """{"action":"update","id":"$id","expectedRevision":"$original","edits":[{"row":0,"column":0,"value":"new"}]}"""

            // A successful edit keeps file identity and type; replaying the old revision cannot clobber it.
            val current = parseSuccess(tool, update).getValue("revision").jsonPrimitive.content
            assertNotEquals(original, current)
            assertEquals(current, parseSuccess(tool, get).getValue("revision").jsonPrimitive.content)
            assertEquals(record.mimeType, files.requireFile(id, null).mimeType)
            assertEquals(record.relativePath, files.requireFile(id, null).relativePath)
            assertEquals(listOf(listOf("new"), listOf("two")), tables.get(id).rows)
            val conflict = tool.execute(update.replace("new", "stale"))
            assertFalse(conflict.success)
            assertContains(checkNotNull(conflict.error), "WRITE_CONFLICT")
            assertEquals("new", tables.get(id).rows[0][0])
        }
    }

    @Test
    fun `one invalid cell leaves every requested cell unchanged`() {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), root)
        val tables = WorkspaceTableService(files)
        val record = tables.create(TableDocument("Times", listOf(TableColumn("Slot")), listOf(listOf("one"))))
        val current = tables.snapshot(record.id)

        // Validate the full batch before publishing, not one cell at a time.
        assertFailsWith<IllegalArgumentException> {
            tables.update(
                record.id,
                current.revision,
                listOf(WorkspaceTableCellInput(0, 0, "valid"), WorkspaceTableCellInput(1, 0, "invalid")),
            )
        }
        assertEquals(current, tables.snapshot(record.id))
    }

    @Test
    fun `model can add remove and rename while keeping cells aligned`() {
        val dbPath = root.resolve("shape.db").toString()
        KnowledgeDbTestFactory.create(dbPath).use { db ->
            val tables = WorkspaceTableService(WorkspaceFileService(db.workspaceFileStore, dbPath))
            val tool = WorkspaceTableTool(tables)
            val record = tables.create(TableDocument("Plan", listOf(TableColumn("Day", "text")), listOf(listOf("Monday"))))
            var revision = tables.snapshot(record.id).revision

            fun edit(
                action: String,
                arguments: String,
            ) {
                val input = """{"action":"$action","id":"${record.id}","expectedRevision":"$revision",$arguments}"""
                revision = parseSuccess(tool, input).getValue("revision").jsonPrimitive.content
            }

            // Appending a column keeps every old cell and inserts a blank into each old row.
            edit("addColumns", """"columns":[{"name":"Note"}]""")
            assertEquals(listOf(listOf("Monday", "")), tables.get(record.id).rows)
            edit("addRows", """"rows":[{"cells":["Tuesday","task"]},{"cells":["Wednesday","later"]}]""")
            edit("renameColumn", """"column":0,"name":"Weekday"""")
            assertEquals(TableColumn("Weekday", "text"), tables.get(record.id).columns.first())

            // Both row indexes refer to the unmodified ordering, not a shifted intermediate table.
            edit("removeRows", """"indexes":[2,0]""")
            edit("removeColumns", """"indexes":[1]""")
            val result = tables.snapshot(record.id)
            assertEquals(listOf(TableColumn("Weekday", "text")), result.document.columns)
            assertEquals(listOf(listOf("Tuesday")), result.document.rows)
            assertEquals(revision, result.revision)

            // The final column cannot be removed while rows still exist; the failed edit leaves the revision untouched.
            val invalid = """{"action":"removeColumns","id":"${record.id}","expectedRevision":"$revision","indexes":[0]}"""
            assertFalse(tool.execute(invalid).success)
            assertEquals(result, tables.snapshot(record.id))
        }
    }

    private fun parseSuccess(
        tool: WorkspaceTableTool,
        input: String,
    ) = tool.execute(input).let {
        assertTrue(it.success, it.error)
        Json.parseToJsonElement(it.content).jsonObject
    }
}
