/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import de.heckenmann.danny.protocol.FileContentRead
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Checks that a stalled PDF parser cannot leave a caller indefinitely blocked on its reply pipe. */
class PdfAttachmentProcessTest {
    @Test
    fun `a stalled child is terminated when the attachment deadline expires`() {
        val child = startStalledChild()
        try {
            val process = PdfAttachmentProcess({ child }, timeoutMillis = 1_000)
            val failure = assertFailsWith<IOException> { process.list(Path.of("unused.pdf")) }
            assertEquals("PDF attachment worker exceeded its deadline", failure.message)
            assertTrue(child.waitFor(5, TimeUnit.SECONDS), "timed-out worker must exit")
        } finally {
            if (child.isAlive) child.destroyForcibly()
        }
    }

    @Test
    fun `closing staging retains input until its actual worker exits`(
        @TempDir staging: Path,
    ) {
        val source =
            object : FileContentRead {
                override val sizeBytes = 1L

                override fun readRange(
                    offset: Long,
                    maximumBytes: Int,
                ): ByteArray = byteArrayOf(1)

                override fun close() = Unit
            }
        val snapshot = ManagedPdfAttachmentSnapshot.stage(source, staging)
        val child = snapshot.startWorker { startStalledChild() }
        try {
            snapshot.close()
            assertTrue(Files.exists(snapshot.workerInput), "A live process retains its input lease")
            assertFailsWith<IllegalStateException> { snapshot.startWorker { error("must not launch") } }

            child.destroyForcibly()
            assertTrue(child.waitFor(5, TimeUnit.SECONDS))
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            val directory = snapshot.workerInput.parent
            while (Files.exists(directory) && System.nanoTime() < deadline) Thread.sleep(25)
            assertFalse(Files.exists(directory), "The private staging directory must be removed after exit")
        } finally {
            if (child.isAlive) child.destroyForcibly()
            snapshot.close()
        }
    }

    private fun startStalledChild(): Process {
        val java =
            ProcessHandle.current().info().command().orElseGet {
                Path.of(System.getProperty("java.home"), "bin", "java").toString()
            }
        val classpath =
            listOf(StalledAttachmentFixture::class.java, Unit::class.java)
                .map {
                    Path.of(
                        it.protectionDomain.codeSource.location
                            .toURI(),
                    )
                }.joinToString(File.pathSeparator)
        return ProcessBuilder(java, "-cp", classpath, StalledAttachmentFixture::class.java.name)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
    }
}

/** A child that accepts one command byte but never sends a reply during the deadline. */
object StalledAttachmentFixture {
    @JvmStatic
    @Suppress("UNUSED_PARAMETER")
    fun main(args: Array<String>) {
        System.`in`.read()
        Thread.sleep(30_000)
    }
}
