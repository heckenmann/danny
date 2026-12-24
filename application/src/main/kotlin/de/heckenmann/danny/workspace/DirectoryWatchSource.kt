/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.DirectoryChangeEvent
import de.heckenmann.danny.protocol.DirectoryChangeKind
import de.heckenmann.danny.protocol.isNormalizedDirectoryChangePath
import java.nio.file.ClosedWatchServiceException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_DELETE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import java.nio.file.WatchEvent
import java.nio.file.WatchKey
import java.util.concurrent.TimeUnit

/** Pull-based event source. Run polling and registration off the UI and never call subscribers inline. */
internal class DirectoryWatchSource(
    private val grantId: String,
    private val root: Path,
    private val isAuthorized: () -> Boolean,
    registrationLimit: Int = 4096,
    private val nanoTime: () -> Long = System::nanoTime,
) : AutoCloseable {
    private val window = DirectoryWatchWindow<String>(TimeUnit.MILLISECONDS.toNanos(100), 256)
    private val watch = root.fileSystem.newWatchService()
    private val registrations =
        try {
            DirectoryWatchRegistrations(root, watch, registrationLimit, isAuthorized).also {
                if (!it.registerTree(root)) window.recordOverflow(nanoTime())
            }
        } catch (failure: Exception) {
            try {
                watch.close()
            } catch (closeFailure: Exception) {
                failure.addSuppressed(closeFailure)
            }
            throw failure
        }

    /** Drain a detached batch or return empty when no window is ready or the grant is no longer live. */
    fun poll(waitMillis: Long = 50): List<DirectoryChangeEvent> {
        require(waitMillis in 0..100)
        if (!isAuthorized()) {
            close()
            return emptyList()
        }
        try {
            watch.poll(waitMillis, TimeUnit.MILLISECONDS)?.let(::process)
        } catch (_: ClosedWatchServiceException) {
            return emptyList()
        }
        if (!isAuthorized()) {
            close()
            return emptyList()
        }
        return when (val batch = window.drainIfReady(nanoTime())) {
            null -> emptyList()
            DirectoryWatchInvalidation.Resync -> listOf(DirectoryChangeEvent(grantId, null, DirectoryChangeKind.OVERFLOW))
            is DirectoryWatchInvalidation.Paths ->
                batch.paths.map { (path, kind) -> DirectoryChangeEvent(grantId, path, kind) }
        }
    }

    override fun close() {
        watch.close()
    }

    private fun process(key: WatchKey) {
        val dir = registrations.livePath(key)
        val now = nanoTime()
        if (dir == null) {
            registrations.removeKey(key)
            window.recordOverflow(now)
            return
        }
        for (event in key.pollEvents()) {
            if (!isAuthorized()) return
            record(dir, event, now)
        }
        if (!key.reset() || registrations.livePath(key) == null) {
            registrations.removeTree(dir)
            window.recordOverflow(now)
        }
    }

    private fun record(
        dir: Path,
        event: WatchEvent<*>,
        now: Long,
    ) {
        val kind =
            when (event.kind()) {
                ENTRY_CREATE -> DirectoryChangeKind.CREATED
                ENTRY_MODIFY -> DirectoryChangeKind.MODIFIED
                ENTRY_DELETE -> DirectoryChangeKind.DELETED
                else -> return window.recordOverflow(now)
            }
        val name = event.context() as? Path ?: return window.recordOverflow(now)
        if (name.isAbsolute || name.nameCount != 1) return window.recordOverflow(now)
        val path = dir.resolve(name)
        val relative = root.relativize(path).joinToString("/")
        if (!isNormalizedDirectoryChangePath(relative)) return window.recordOverflow(now)
        when {
            kind == DirectoryChangeKind.DELETED -> registrations.removeTree(path)
            kind == DirectoryChangeKind.CREATED && Files.isDirectory(path, NOFOLLOW_LINKS) -> {
                if (!registrations.registerTree(path)) window.recordOverflow(now)
            }
        }
        window.record(relative, now, kind)
    }
}
