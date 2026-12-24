/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.DirectoryChangeEvent
import jakarta.annotation.PreDestroy
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import java.io.Closeable
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Bounded grant-scoped change notifications for explicitly subscribed application consumers. */
@Component
internal class DirectoryWatchEventSource(
    private val source: DirectoryWatchDispatcher,
) {
    private val listeners = DirectoryWatchSubscriptions()
    private val streams = ConcurrentHashMap<DirectoryWatchSubscription, DirectoryWatchDrain>()
    private val drainPool =
        ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS, ArrayBlockingQueue(128)) { job ->
            Thread(job, "directory-watch-delivery").apply { isDaemon = true }
        }
    private val worker = Thread(::dispatch, "directory-watch-dispatch").apply { isDaemon = true }

    @Volatile
    private var stopped = false

    /** Start exactly one consumer of the application watch signal. */
    @EventListener(ApplicationReadyEvent::class)
    @Synchronized
    fun start() {
        if (!stopped && worker.state == Thread.State.NEW) worker.start()
    }

    /** Attach an explicitly chosen consumer to one exact active grant generation. */
    @Synchronized
    fun subscribe(
        grantId: String,
        consumer: DirectoryWatchConsumer,
    ): DirectoryWatchAdmission {
        if (stopped) return DirectoryWatchAdmission.Rejected(DirectoryWatchRejection.UNAVAILABLE)
        val authority = source.captureSubscriber(grantId)
        if (authority == null || !authority()) return DirectoryWatchAdmission.Rejected(DirectoryWatchRejection.DENIED)
        val subscription =
            listeners.subscribe(grantId, authority)
                ?: return DirectoryWatchAdmission.Rejected(DirectoryWatchRejection.CAPACITY)
        val drain =
            DirectoryWatchDrain(
                subscription = subscription,
                executor = drainPool,
                isReady = consumer.ready,
                send = consumer.receive,
                finish = { failure ->
                    streams.remove(subscription)
                    consumer.finish(failure)
                },
            )
        streams[subscription] = drain
        return DirectoryWatchAdmission.Accepted(
            request = drain::requestDrain,
            cancel = {
                streams.remove(subscription)
                drain.close()
            },
        )
    }

    private fun dispatch() {
        while (!stopped) {
            try {
                val deliveries = source.awaitBatch(1_000)
                if (source.takeAuthorizationChange()) streams.values.forEach(DirectoryWatchDrain::requestDrain)
                for (delivery in deliveries) {
                    listeners.publish(delivery).forEach { streams[it]?.requestDrain() }
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            } catch (_: RuntimeException) {
                directoryWatchWarning.report()
            }
        }
    }

    /** Cancel bounded work and discard notifications when the application stops. */
    @PreDestroy
    @Synchronized
    fun shutdown() {
        stopped = true
        worker.interrupt()
        streams.values.forEach(DirectoryWatchDrain::close)
        streams.clear()
        drainPool.shutdownNow()
    }
}

/** A consumer keeps its own lifecycle and receives only bounded grant-relative notifications. */
internal class DirectoryWatchConsumer(
    val ready: () -> Boolean,
    val receive: (List<DirectoryChangeEvent>) -> Unit,
    val finish: (Exception?) -> Unit,
)

/** After admission, the consumer controls delivery readiness and owns cancellation. */
internal sealed interface DirectoryWatchAdmission {
    class Accepted(
        private val request: () -> Unit,
        private val cancel: () -> Unit,
    ) : DirectoryWatchAdmission,
        Closeable {
        /** Notify the dispatcher that the consumer can accept another batch. */
        fun requestDrain() = request()

        override fun close() = cancel()
    }

    class Rejected(
        val reason: DirectoryWatchRejection,
    ) : DirectoryWatchAdmission
}

/** Distinguishes lack of access from temporary subscription unavailability. */
internal enum class DirectoryWatchRejection { DENIED, CAPACITY, UNAVAILABLE }
