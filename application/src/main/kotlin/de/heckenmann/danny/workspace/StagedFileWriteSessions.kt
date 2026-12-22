/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.io.Closeable
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Bounded, owner-scoped upload sessions. The adapter supplies a verified owner and a trusted publication routine.
 * Call [reapExpired] on the owning service's maintenance schedule as well as on incoming requests.
 */
internal class StagedFileWriteSessions<T>(
    private val maximumSessions: Int = 16,
    private val idleNanos: Long = TimeUnit.MINUTES.toNanos(2),
    private val nowNanos: () -> Long = System::nanoTime,
    private val usableSpace: (Path) -> Long = { Files.getFileStore(it).usableSpace },
) : Closeable {
    private var closed = false
    private val sessions = mutableMapOf<String, Session<T>>()

    init {
        require(maximumSessions > 0 && idleNanos > 0) { "Invalid file write session limits" }
    }

    /** Opens a session with its final destination bound at creation, not chosen again at finish. */
    fun begin(
        owner: String,
        privateDirectory: Path,
        size: Long,
        publish: (Path) -> T,
    ): String {
        require(owner.isNotBlank()) { "A file write requires a verified owner" }
        require(size >= 0) { "Invalid file transfer length" }
        reapExpired()
        return synchronized(sessions) {
            check(!closed) { "File write sessions are closed" }
            check(sessions.size < maximumSessions) { "Too many active file writes" }
            checkStagingCapacity(privateDirectory, size)
            val id = UUID.randomUUID().toString()
            val staged = StagedFileWrite.open(privateDirectory, size)
            sessions[id] = Session(owner, staged, publish, nowNanos(), privateDirectory)
            id
        }
    }

    fun append(
        owner: String,
        id: String,
        offset: Long,
        bytes: ByteArray,
    ): Long =
        withSession(owner, id) { session ->
            try {
                session.staged.append(offset, bytes).also { session.lastAccessNanos = nowNanos() }
            } catch (failure: IOException) {
                try {
                    discard(id, session)
                } catch (cleanupFailure: IOException) {
                    failure.addSuppressed(cleanupFailure)
                }
                throw failure
            }
        }

    fun finish(
        owner: String,
        id: String,
        checksum: ByteArray?,
    ): T =
        withSession(owner, id) { session ->
            try {
                session.staged.finish(checksum, session.publish)
            } finally {
                discard(id, session)
            }
        }

    fun abort(
        owner: String,
        id: String,
    ) = withSession(owner, id) { discard(id, it) }

    /** Reclaims idle staging without waiting for currently active disk writes. */
    fun reapExpired() {
        val snapshot = synchronized(sessions) { sessions.toList() }
        for ((id, session) in snapshot) {
            if (!session.lock.tryLock()) continue
            try {
                if (contains(id, session) && expired(session)) discard(id, session)
            } finally {
                session.lock.unlock()
            }
        }
    }

    /** Stops admission and discards this service's remaining partial files. */
    override fun close() {
        val snapshot =
            synchronized(sessions) {
                closed = true
                sessions.toList()
            }
        var failure: IOException? = null
        for ((id, session) in snapshot) {
            session.lock.withLock {
                try {
                    if (contains(id, session)) discard(id, session)
                } catch (cleanupFailure: IOException) {
                    if (failure == null) failure = cleanupFailure else failure.addSuppressed(cleanupFailure)
                }
            }
        }
        failure?.let { throw it }
    }

    private fun <R> withSession(
        owner: String,
        id: String,
        action: (Session<T>) -> R,
    ): R {
        val session = synchronized(sessions) { sessions[id]?.takeUnless { closed }?.takeIf { it.owner == owner } }
        checkNotNull(session) { "File write session is unavailable" }
        check(session.lock.tryLock()) { "A file write is already in progress for this session" }
        try {
            check(contains(id, session)) { "File write session is unavailable" }
            if (expired(session)) {
                discard(id, session)
                error("File write session is unavailable")
            }
            return action(session)
        } finally {
            session.lock.unlock()
        }
    }

    private fun checkStagingCapacity(
        directory: Path,
        incomingSize: Long,
    ) {
        // Sample remaining work before probing free space so writes between the two cannot overbook space.
        check(sessions.values.all { it.stagingDirectory == directory }) { "Upload sessions must use one staging directory" }
        val reservations = sessions.values.map { it.staged.remainingBytes }
        var available = usableSpace(directory).coerceAtLeast(0)
        for (reservation in reservations) {
            if (reservation > available) throw StagedFileWriteException(StagedFileWriteFailure.INSUFFICIENT_DISK_SPACE)
            available -= reservation
        }
        if (incomingSize > available) throw StagedFileWriteException(StagedFileWriteFailure.INSUFFICIENT_DISK_SPACE)
    }

    private fun expired(session: Session<T>): Boolean = nowNanos() - session.lastAccessNanos >= idleNanos

    private fun contains(
        id: String,
        session: Session<T>,
    ): Boolean = synchronized(sessions) { sessions[id] === session }

    private fun discard(
        id: String,
        session: Session<T>,
    ) {
        session.staged.close()
        synchronized(sessions) { sessions.remove(id, session) }
    }

    private class Session<T>(
        val owner: String,
        val staged: StagedFileWrite,
        val publish: (Path) -> T,
        var lastAccessNanos: Long,
        val stagingDirectory: Path,
        val lock: ReentrantLock = ReentrantLock(),
    )
}
