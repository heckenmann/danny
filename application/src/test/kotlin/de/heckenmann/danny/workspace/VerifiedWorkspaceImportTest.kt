/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.protocol.MAX_INLINE_WORKSPACE_PAYLOAD_BYTES
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.SPARSE
import java.nio.file.StandardOpenOption.WRITE
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Checks that verified upload publication preserves the managed import policies. */
class VerifiedWorkspaceImportTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun `listing remains available while a local import is staged`() {
        val service = WorkspaceFileService(FakeWorkspaceFileStore(), directory)
        val existing = service.importFile("existing.txt", "existing".toByteArray())
        val source = Files.writeString(directory.resolve("source.txt"), "imported")
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val blockingSource =
            object : File(source.toString()) {
                override fun toPath(): Path {
                    entered.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                    return source
                }
            }
        val executor = Executors.newSingleThreadExecutor()
        try {
            val result = executor.submit<WorkspaceFileRecord> { service.importFile(blockingSource) }
            check(entered.await(10, TimeUnit.SECONDS))
            assertEquals(listOf(existing.id), service.listFiles().map { it.id })
            release.countDown()
            val imported = result.get(10, TimeUnit.SECONDS)
            assertEquals("imported", Files.readString(service.workspaceRoot().resolve(imported.relativePath)))
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun `verified upload bypasses only the whole file byte limit and still sanitizes names`() {
        val root = Files.createDirectory(directory.resolve("workspace")).toRealPath()
        val partial = directory.resolve("upload.part")
        val end = MAX_INLINE_WORKSPACE_PAYLOAD_BYTES + 10
        FileChannel.open(partial, CREATE_NEW, WRITE, SPARSE).use {
            it.write(ByteBuffer.wrap(byteArrayOf(21)), end)
        }
        val events = mutableListOf<String?>()
        val imports = importOperations(root, events)
        val persisted = imports.importVerifiedFile("imports", "odd@file.bin", partial)
        assertEquals(end + 1, persisted.sizeBytes)
        assertEquals("odd_file.bin", persisted.originalName)
        assertEquals("import", events.single())

        val rejected = ByteArray(MAX_INLINE_WORKSPACE_PAYLOAD_BYTES.toInt() + 1)
        assertFailsWith<IllegalArgumentException> { imports.importFile("imports", "legacy.bin", rejected) }
    }

    @Test
    fun `verified upload cannot publish into private skill catalog directories`() {
        val root = Files.createDirectory(directory.resolve("workspace")).toRealPath()
        val partial = Files.writeString(directory.resolve("upload.part"), "verified")
        val events = mutableListOf<String?>()
        assertFailsWith<IllegalArgumentException> {
            importOperations(root, events).importVerifiedFile("skills/.revisions", "example.bin", partial)
        }
        assertEquals(emptyList(), events)
        assertEquals(0L, Files.list(root).use { it.count() })
    }

    @Test
    fun `local file import above 50 MiB is streamed through private staging`() {
        val root = Files.createDirectory(directory.resolve("workspace")).toRealPath()
        val source = directory.toRealPath().resolve("source.bin")
        val end = MAX_INLINE_WORKSPACE_PAYLOAD_BYTES + 123
        FileChannel.open(source, CREATE_NEW, WRITE, SPARSE).use {
            it.write(ByteBuffer.wrap(byteArrayOf(42)), end)
        }
        val events = mutableListOf<String?>()
        val imported = importOperations(root, events).importFile(source.toFile())
        assertEquals(end + 1, imported.sizeBytes)
        assertEquals(listOf<String?>("import"), events)
        assertEquals(
            42.toByte(),
            FileChannel.open(root.resolve(imported.relativePath)).use {
                ByteBuffer.allocate(1).also { buffer -> assertEquals(1, it.read(buffer, end)) }.get(0)
            },
        )
        assertEquals(setOf(root, source), Files.list(directory.toRealPath()).use { it.toList().toSet() })
    }

    @Test
    fun `production import canonicalizes an aliased data-root ancestor`() {
        val real = Files.createDirectory(directory.resolve("profile")).toRealPath()
        val alias = directory.resolve("profile-alias")
        assumeTrue(runCatching { Files.createSymbolicLink(alias, real) }.isSuccess)
        val service = WorkspaceFileService(FakeWorkspaceFileStore(), alias.toAbsolutePath())
        val source = Files.writeString(directory.resolve("fixture.txt"), "canonical workspace")
        val imported = service.importFile(source.toFile())
        assertEquals(real.resolve("workspace").toRealPath(), service.workspaceRoot())
        assertEquals("canonical workspace", Files.readString(service.workspaceRoot().resolve(imported.relativePath)))
    }

    private fun importOperations(
        root: Path,
        events: MutableList<String?>,
    ): WorkspaceFileImportOperations =
        WorkspaceFileImportOperations(
            // Match WorkspaceFilePaths.workspaceRoot, which returns an absolute real path.
            workspaceRoot = { root },
            dataRoot = { directory },
            resolveDirectory = { root.resolve(it).also { target -> WorkspaceFileDirectories.ensure(target, root) } },
            recordFile = { path, name, _ ->
                WorkspaceFileRecord(
                    id = "test-id",
                    relativePath = root.relativize(path).toString(),
                    originalName = name,
                    mimeType = "application/octet-stream",
                    sizeBytes = Files.size(path),
                    sha256 = "",
                    extractedText = null,
                    importedAt = Instant.EPOCH,
                    updatedAt = Instant.EPOCH,
                )
            },
            recordActivity = { _, _, operation, _, _ -> events += operation },
        )
}
