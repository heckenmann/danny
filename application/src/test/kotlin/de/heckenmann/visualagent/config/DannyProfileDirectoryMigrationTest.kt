package de.heckenmann.visualagent.config

import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.WRITE
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Exercises profile copy and retry using only synthetic files in an isolated test directory. */
class DannyProfileDirectoryMigrationTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `first launch copies the legacy profile and second launch retains Danny edits`() {
        val old = Files.createDirectory(root.resolve("Visual Agent"))
        val target = root.resolve("Danny")
        val server = Files.createDirectory(old.resolve("server"))
        val database = Files.writeString(server.resolve("visual-agent.db.mv.db"), "synthetic database")
        val settings = Files.writeString(old.resolve("settings"), "old settings")
        val migration = DannyProfileDirectoryMigration()

        migration.migrate(old, target)
        assertEquals("synthetic database", Files.readString(target.resolve("server").resolve(database.fileName)))
        assertEquals("old settings", Files.readString(target.resolve(settings.fileName)))

        Files.writeString(target.resolve(settings.fileName), "Danny edits")
        migration.migrate(old, target)
        assertEquals("Danny edits", Files.readString(target.resolve(settings.fileName)))
        assertEquals("old settings", Files.readString(settings))
    }

    @Test
    fun `failed staging never creates an empty profile and a retry can succeed`() {
        val old = Files.createDirectory(root.resolve("Visual Agent"))
        val target = root.resolve("Danny")
        val settings = Files.writeString(old.resolve("settings"), "old settings")
        val failing =
            DannyProfileDirectoryMigration { _, staging ->
                Files.writeString(staging.resolve("partial"), "incomplete")
                error("Simulated interrupted copy")
            }
        assertFailsWith<IllegalStateException> { failing.migrate(old, target) }
        assertFalse(Files.exists(target))
        assertEquals("old settings", Files.readString(settings))

        DannyProfileDirectoryMigration().migrate(old, target)
        assertEquals("old settings", Files.readString(target.resolve(settings.fileName)))
        assertFalse(Files.exists(target.resolve("partial")))
    }

    @Test
    fun `an open legacy database blocks the copy without touching the old profile`() {
        val old = Files.createDirectory(root.resolve("Visual Agent"))
        val target = root.resolve("Danny")
        val database = Files.writeString(old.resolve("visual-agent.db.mv.db"), "synthetic database")

        FileChannel.open(database, WRITE).use { channel ->
            channel.lock().use {
                val error = assertFailsWith<DannyProfileMigrationFailure> { DannyProfileDirectoryMigration().migrate(old, target) }
                assertEquals(DannyProfileMigrationFailure.Kind.LEGACY_RUNNING, error.kind)
                assertTrue(error.userMessage().startsWith("Close Visual Agent"))
            }
        }
        assertFalse(Files.exists(target))
        assertEquals("synthetic database", Files.readString(database))
    }

    @Test
    fun `an existing Danny directory without a migration marker is never overwritten`() {
        val old = Files.createDirectory(root.resolve("Visual Agent"))
        val target = Files.createDirectory(root.resolve("Danny"))
        Files.writeString(old.resolve("settings"), "old settings")
        val settings = Files.writeString(target.resolve("settings"), "Danny settings")

        val failure = assertFailsWith<DannyProfileMigrationFailure> { DannyProfileDirectoryMigration().migrate(old, target) }
        assertEquals(DannyProfileMigrationFailure.Kind.TARGET_EXISTS, failure.kind)
        assertFalse(failure.userMessage().contains(target.toString()))
        assertEquals("Danny settings", Files.readString(settings))
    }

    @Test
    fun `a terminated process leaves only a private stage that the next launch replaces`() {
        val old = Files.createDirectory(root.resolve("Visual Agent"))
        val target = root.resolve("Danny")
        val staging = root.resolve(".Danny-profile-staging-v1")
        val settings = Files.writeString(old.resolve("settings"), "old settings")
        val child = startInterruptedCopy(old, target)
        try {
            assertTrue(child.waitFor(30, TimeUnit.SECONDS), "Migration child did not exit")
            assertEquals(73, child.exitValue(), child.inputStream.bufferedReader().use { it.readText() })
            assertTrue(Files.exists(staging.resolve("profile/partial")))
            assertFalse(Files.exists(target))
        } finally {
            if (child.isAlive) child.destroyForcibly().waitFor(10, TimeUnit.SECONDS)
        }

        DannyProfileDirectoryMigration().migrate(old, target)

        assertEquals("old settings", Files.readString(target.resolve(settings.fileName)))
        assertEquals("old settings", Files.readString(settings))
        assertFalse(Files.exists(target.resolve("partial")))
        assertFalse(Files.exists(staging))
    }

    @Test
    fun `an unrecognized staging directory is left untouched`() {
        val old = Files.createDirectory(root.resolve("Visual Agent"))
        val target = root.resolve("Danny")
        val staging = Files.createDirectory(root.resolve(".Danny-profile-staging-v1"))
        val unrelatedFile = Files.writeString(staging.resolve("notes"), "keep")

        val failure = assertFailsWith<DannyProfileMigrationFailure> { DannyProfileDirectoryMigration().migrate(old, target) }

        assertEquals(DannyProfileMigrationFailure.Kind.STAGING_CONFLICT, failure.kind)
        assertEquals("keep", Files.readString(unrelatedFile))
        assertFalse(Files.exists(target))
    }

    private fun startInterruptedCopy(
        old: Path,
        target: Path,
    ): Process {
        val executable = if (System.getProperty("os.name").startsWith("Windows")) "java.exe" else "java"
        val java = Path.of(System.getProperty("java.home"), "bin", executable)
        val classpath =
            listOf(InterruptedCopy::class.java, DannyProfileDirectoryMigration::class.java, Unit::class.java)
                .joinToString(File.pathSeparator) {
                    val codeSource = it.protectionDomain.codeSource
                    val uri = codeSource.location.toURI()
                    Path.of(uri).toString()
                }
        return ProcessBuilder(
            java.toString(),
            "-cp",
            classpath,
            InterruptedCopy::class.java.name,
            old.toString(),
            target.toString(),
        ).redirectErrorStream(true).start()
    }

    /** Test-only child entry point that terminates the JVM without unwinding the migration. */
    object InterruptedCopy {
        /** Stops the child after the first synthetic file is staged. */
        @JvmStatic
        fun main(args: Array<String>) {
            DannyProfileDirectoryMigration { _, staging ->
                Files.writeString(staging.resolve("partial"), "incomplete")
                Runtime.getRuntime().halt(73)
            }.migrate(Path.of(args[0]), Path.of(args[1]))
        }
    }
}
