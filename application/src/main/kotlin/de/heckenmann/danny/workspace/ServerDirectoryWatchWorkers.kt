/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask

/** Owns server-side watchers. Scope one instance to application lifetime, not a UI subscription. */
internal class ServerDirectoryWatchWorkers(
    private val handoff: DirectoryWatchHandoff,
    private val executor: ExecutorService = Executors.newVirtualThreadPerTaskExecutor(),
) : AutoCloseable {
    private val running = ConcurrentHashMap<String, Worker>()
    private var closed = false

    /** Replace a grant's worker only after checking that the persisted grant is still authoritative. */
    @Synchronized
    fun start(
        grantId: String,
        root: Path,
        validateRoot: (Path) -> Unit = {},
        authorized: () -> Boolean,
    ): DirectoryWatchHandoff.Generation? {
        if (closed || !authorized()) return null
        stop(grantId)
        val generation = handoff.bind(grantId, initialReconcile = false) ?: return null
        val task =
            FutureTask<Unit> {
                try {
                    runDirectoryWatchLoop(
                        grantId,
                        root,
                        validateRoot,
                        authorized = { handoff.isCurrent(generation) && authorized() },
                        offer = { handoff.offer(generation, it) },
                        requireResync = { handoff.requireResync(generation) },
                    )
                } finally {
                    forget(generation)
                }
            }
        val worker = Worker(generation, task)
        running[grantId] = worker
        try {
            executor.execute(task)
        } catch (failure: RuntimeException) {
            if (running.remove(grantId, worker)) handoff.unbind(generation)
            throw failure
        }
        return generation
    }

    /** Invalidate pending batches before cancelling native polling and registration. */
    @Synchronized
    fun stop(grantId: String) {
        running.remove(grantId)?.let {
            handoff.unbind(it.generation)
            it.task.cancel(true)
        }
    }

    override fun close() {
        synchronized(this) {
            if (closed) return
            closed = true
            running.keys.toList().forEach(::stop)
            executor.shutdownNow()
        }
    }

    @Synchronized
    private fun forget(generation: DirectoryWatchHandoff.Generation) {
        if (running[generation.grantId]?.generation === generation) {
            running.remove(generation.grantId)
            handoff.unbind(generation)
        }
    }

    /** Couples one server grant generation with its native watcher. */
    private data class Worker(
        /** Exact handoff identity held until this worker stops. */
        val generation: DirectoryWatchHandoff.Generation,
        /** Blocking WatchService task for this generation. */
        val task: FutureTask<Unit>,
    )
}
