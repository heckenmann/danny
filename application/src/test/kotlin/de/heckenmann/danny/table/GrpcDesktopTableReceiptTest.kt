/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table
import de.heckenmann.danny.protocol.v1.DesktopTableColumn
import de.heckenmann.danny.protocol.v1.DesktopTableFormat
import de.heckenmann.danny.protocol.v1.DesktopTableOpen
import de.heckenmann.danny.protocol.v1.DesktopTableRow
import de.heckenmann.danny.protocol.v1.DesktopTableSave
import de.heckenmann.danny.workspace.WorkspaceFileActivityEventBus
import io.grpc.Status
import io.grpc.StatusRuntimeException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Checks that a notification cannot turn a committed table save into an error or the wrong receipt. */
class GrpcDesktopTableReceiptTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `opening another table waits for post-save workspace reconciliation`() {
        withTableRpc(root) { rpc, files, _ ->
            val other = rpc.saveTable(DesktopTableSave.newBuilder().setContent(deskDraft("other")).build())
            val opened = DesktopTableOpen.newBuilder().setId(other.id).build()
            val started = CountDownLatch(1)
            // Model a listener holding the metadata lock while Save and switch opens the next file.
            val result =
                files.syncOperations.managedMutation {
                    val pending =
                        CompletableFuture.supplyAsync {
                            started.countDown()
                            rpc.openTable(opened)
                        }
                    assertTrue(started.await(5, TimeUnit.SECONDS))
                    assertFailsWith<TimeoutException> { pending.get(500, TimeUnit.MILLISECONDS) }
                    pending
                }
            assertEquals(other, result.get(5, TimeUnit.SECONDS))
        }
    }

    @Test
    fun `desktop save reports the committed revision not the next writers content`() {
        val events = WorkspaceFileActivityEventBus()
        withTableRpcAndGrants(root, events) { rpc, files, tables, _, _ ->
            val created = rpc.saveTable(DesktopTableSave.newBuilder().setContent(deskDraft("original")).build())
            val before = tables.snapshot(created.id)
            val outside = TableDocumentCodec.encode(before.document.copy(rows = listOf(listOf("outside"))))
            // Interleave a second writer at the post-commit notification, before the RPC returns.
            events
                .addListener { event ->
                    if (event.operation == "write") Files.write(files.workspaceRoot().resolve(before.record.relativePath), outside)
                }.use {
                    val request =
                        DesktopTableSave
                            .newBuilder()
                            .setId(created.id)
                            .setExpectedRevision(created.revision)
                            .setContent(deskDraft("own"))
                    val saved = rpc.saveTable(request.build())
                    assertEquals("own", saved.content.getRows(0).getCells(0))
                    val current = rpc.openTable(DesktopTableOpen.newBuilder().setId(created.id).build())
                    assertEquals("outside", current.content.getRows(0).getCells(0))
                    assertNotEquals(current.revision, saved.revision)
                    val stale =
                        assertFailsWith<StatusRuntimeException> {
                            rpc.saveTable(request.setExpectedRevision(saved.revision).build())
                        }
                    assertEquals(Status.Code.ABORTED, stale.status.code)
                }
        }
    }

    @Test
    fun `saving a literal in ODS succeeds even if the workbook becomes unavailable immediately after publication`() {
        val events = WorkspaceFileActivityEventBus()
        withTableRpcAndGrants(root, events) { rpc, files, tables, _, _ ->
            val draft =
                deskDraft("Artikel")
                    .toBuilder()
                    .setFormat(DesktopTableFormat.DESKTOP_TABLE_FORMAT_ODS)
                    .setColumns(0, DesktopTableColumn.newBuilder().setName("A"))
            val created = rpc.saveTable(DesktopTableSave.newBuilder().setContent(draft).build())
            val path = files.workspaceRoot().resolve(tables.snapshot(created.id).record.relativePath)
            val parked = root.resolve("saved.ods")
            val request =
                DesktopTableSave
                    .newBuilder()
                    .setId(created.id)
                    .setExpectedRevision(created.revision)
                    .setContent(draft.setRows(0, DesktopTableRow.newBuilder().addCells("Stifte")))
                    .build()
            // Simulate an unavailable post-write read without sleeps or racing test threads.
            val saved =
                events
                    .addListener { event ->
                        if (event.operation == "write") Files.move(path, parked)
                    }.use { rpc.saveTable(request) }
            Files.move(parked, path)
            assertEquals("Stifte", saved.content.getRows(0).getCells(0))
            assertEquals(saved, rpc.openTable(DesktopTableOpen.newBuilder().setId(created.id).build()))
        }
    }
}
