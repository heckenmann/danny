/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.util.UUID
import java.util.concurrent.TimeUnit

/** Bounded session table; callers must supply the authenticated transport owner's identity. */
internal class FileRangeReadSessions(
    private val nowNanos: () -> Long = System::nanoTime,
    private val idleNanos: Long = TimeUnit.MINUTES.toNanos(2),
    private val maximumSessions: Int = 32,
) {
    private val sessions = mutableMapOf<String, Session>()

    fun open(
        owner: String,
        source: LocalFileRangeSource,
    ): FileRangeReadTicket {
        require(owner.isNotBlank()) { "A file read requires a verified owner" }
        val revision = source.stat()
        synchronized(sessions) {
            val now = nowNanos()
            sessions.values.removeIf { !it.reading && expired(it, now) }
            check(sessions.size < maximumSessions) { "Too many active file reads" }
            val id = UUID.randomUUID().toString()
            sessions[id] = Session(owner, source, revision, now)
            return FileRangeReadTicket(id, revision.size)
        }
    }

    fun read(
        owner: String,
        id: String,
        offset: Long,
        length: Int,
    ): ByteArray {
        val session =
            synchronized(sessions) {
                val current = owned(owner, id)
                check(!current.reading) { "A read is already in progress for this session" }
                if (expired(current, nowNanos())) {
                    sessions.remove(id)
                    error("File read session is unavailable")
                }
                current.reading = true
                current
            }
        try {
            val bytes = session.source.read(session.revision, offset, length)
            synchronized(sessions) { owned(owner, id) }
            return bytes
        } finally {
            synchronized(sessions) {
                session.reading = false
                if (session.closed) {
                    sessions.remove(id)
                } else {
                    session.lastAccessNanos = nowNanos()
                }
            }
        }
    }

    fun close(
        owner: String,
        id: String,
    ) {
        synchronized(sessions) {
            val session = owned(owner, id)
            session.closed = true
            if (!session.reading) sessions.remove(id)
        }
    }

    private fun owned(
        owner: String,
        id: String,
    ): Session = checkNotNull(sessions[id]?.takeIf { it.owner == owner && !it.closed }) { "File read session is unavailable" }

    private fun expired(
        session: Session,
        now: Long,
    ): Boolean = now - session.lastAccessNanos >= idleNanos

    private class Session(
        val owner: String,
        val source: LocalFileRangeSource,
        val revision: LocalFileRevision,
        var lastAccessNanos: Long,
        var reading: Boolean = false,
        var closed: Boolean = false,
    )
}

/** Safe read-session information suitable for returning through a transport. */
internal data class FileRangeReadTicket(
    /** Opaque handle scoped to the authenticated owner and source revision. */
    val id: String,
    /** File length at the time the session opened, without loading its contents. */
    val size: Long,
)
