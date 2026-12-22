/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.ClientDirectoryCapabilityRegistration
import de.heckenmann.danny.protocol.DirectoryChangeEvent
import de.heckenmann.danny.protocol.DirectoryChangeKind
import jakarta.annotation.PreDestroy
import org.springframework.stereotype.Service
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask

/** Runs the owner-side watcher for the embedded desktop's local capability. */
@Service
class EmbeddedDirectoryWatchLifecycle internal constructor(
    private val registry: ClientDirectoryCapabilityRegistry,
    private val ingress: ClientDirectoryWatchIngress,
    private val protectedDirectories: DannyProtectedDirectoryPolicy,
) {
    private val executor = Executors.newVirtualThreadPerTaskExecutor()
    private val workers = mutableMapOf<String, Worker>()
    private var closed = false

    /** Call only after the user-approved client grant has been persisted or reactivated. */
    @Synchronized
    internal fun start(registration: ClientDirectoryCapabilityRegistration) {
        if (closed) return
        val target = registry.embeddedWatchTarget(registration) ?: return
        val publisher = ingress.open(registration, target.access) ?: return
        stop(registration.grantId)
        val task =
            FutureTask<Unit> {
                try {
                    runDirectoryWatchLoop(
                        grantId = registration.grantId,
                        root = target.root,
                        validateRoot = protectedDirectories::requireGrantable,
                        authorized = publisher.isConnectionLive,
                        offer = { ingress.offer(publisher, it) },
                        requireResync = {
                            ingress.offer(publisher, listOf(DirectoryChangeEvent(registration.grantId, null, DirectoryChangeKind.OVERFLOW)))
                        },
                    )
                } finally {
                    forget(registration.grantId, publisher)
                }
            }
        workers[registration.grantId] = Worker(publisher, task)
        executor.execute(task)
    }

    /** Revoke the local watch and invalidate its pending event batch. */
    @Synchronized
    internal fun stop(grantId: String) {
        workers.remove(grantId)?.let {
            ingress.close(it.publisher)
            it.task.cancel(true)
        }
    }

    /** Dispose of owner-side watchers before embedded application shutdown. */
    @PreDestroy
    @Synchronized
    fun shutdown() {
        closed = true
        workers.keys.toList().forEach(::stop)
        executor.shutdownNow()
    }

    @Synchronized
    private fun forget(
        grantId: String,
        publisher: ClientDirectoryWatchIngress.Publisher,
    ) {
        if (workers[grantId]?.publisher === publisher) workers.remove(grantId)
        ingress.close(publisher)
    }

    /** Couples an owner publisher with the task that observes its local filesystem. */
    private data class Worker(
        /** Exact live publisher owned by this watcher. */
        val publisher: ClientDirectoryWatchIngress.Publisher,
        /** Blocking WatchService task cancelled when the owner disconnects. */
        val task: FutureTask<Unit>,
    )
}
