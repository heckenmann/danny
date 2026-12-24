/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileStore
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith

class FileRangeReadSessionsTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun `managed range reads avoid full metadata reconciliation and stop after deletion`() {
        val backing = FakeWorkspaceFileStore()
        var rejectReconciliation = false
        val store =
            object : WorkspaceFileStore by backing {
                override fun getWorkspaceFileByPath(relativePath: String) =
                    backing.getWorkspaceFileByPath(relativePath).also {
                        check(!rejectReconciliation) { "Range reads must not reconcile the complete file" }
                    }
            }
        val files = WorkspaceFileService(store, temp.resolve("data/danny.db").toString())
        val record = files.writeText("sample.txt", "abcdef")
        rejectReconciliation = true

        files.rangeSource(record.id).openFileRead().use { read ->
            assertContentEquals("bc".toByteArray(), read.readRange(1, 2))
            assertContentEquals("ef".toByteArray(), read.readRange(4, 2))
            backing.deleteWorkspaceFile(record.id)
            assertFails { read.readRange(0, 1) }
        }
    }

    @Test
    fun `tickets are restricted to the owner and can be closed`() {
        val sessions = FileRangeReadSessions()
        val path = Files.write(temp.resolve("data"), byteArrayOf(1, 2, 3))
        val ticket = sessions.open("owner", LocalFileRangeSource { path })

        assertEquals(3L, ticket.size)
        assertFailsWith<IllegalStateException> { sessions.read("other", ticket.id, 0, 1) }
        assertFailsWith<IllegalStateException> { sessions.close("other", ticket.id) }
        assertContentEquals(byteArrayOf(2, 3), sessions.read("owner", ticket.id, 1, 2))
        sessions.close("owner", ticket.id)
        assertFailsWith<IllegalStateException> { sessions.read("owner", ticket.id, 0, 1) }
    }

    @Test
    fun `unused sessions expire and release bounded capacity`() {
        var time = 0L
        val sessions = FileRangeReadSessions({ time }, idleNanos = 10, maximumSessions = 1)
        val path = Files.write(temp.resolve("data"), byteArrayOf(1))
        val source = LocalFileRangeSource { path }
        val first = sessions.open("owner", source)
        assertFailsWith<IllegalStateException> { sessions.open("owner", source) }

        time = 9
        assertContentEquals(byteArrayOf(1), sessions.read("owner", first.id, 0, 1))
        time = 18
        assertFailsWith<IllegalStateException> { sessions.open("owner", source) }
        time = 19
        val second = sessions.open("owner", source)
        assertFailsWith<IllegalStateException> { sessions.read("owner", first.id, 0, 1) }
        assertContentEquals(byteArrayOf(1), sessions.read("owner", second.id, 0, 1))
    }

    @Test
    fun `closing an active ticket withholds its result and releases capacity`() {
        val sessions = FileRangeReadSessions(maximumSessions = 1)
        val path = Files.write(temp.resolve("data"), byteArrayOf(1))
        lateinit var ticket: FileRangeReadTicket
        var resolutions = 0
        val source =
            LocalFileRangeSource {
                if (++resolutions == 3) {
                    sessions.close("owner", ticket.id)
                    assertFailsWith<IllegalStateException> { sessions.open("owner", LocalFileRangeSource { path }) }
                }
                path
            }
        ticket = sessions.open("owner", source)

        assertFailsWith<IllegalStateException> { sessions.read("owner", ticket.id, 0, 1) }
        val next = sessions.open("owner", source)
        assertContentEquals(byteArrayOf(1), sessions.read("owner", next.id, 0, 1))
    }
}
