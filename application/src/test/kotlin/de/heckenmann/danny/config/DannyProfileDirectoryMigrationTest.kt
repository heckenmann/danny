<<<<<<< HEAD:application/src/test/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigrationTest.kt
package de.heckenmann.danny.config

import de.heckenmann.danny.protocol.ProjectMetadata
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.PosixFilePermissions
=======
package de.heckenmann.visualagent.config

import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.WRITE
>>>>>>> codex/issue-58-remote-backup:application/src/test/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigrationTest.kt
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
<<<<<<< HEAD:application/src/test/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigrationTest.kt
        val old = Files.createDirectory(root.resolve("${ProjectMetadata.LEGACY_PROFILE_NAME}"))
        val target = root.resolve(ProjectMetadata.PROFILE_NAME)
=======
        val old = Files.createDirectory(root.resolve("Visual Agent"))
        val target = root.resolve("Danny")
>>>>>>> codex/issue-58-remote-backup:application/src/test/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigrationTest.kt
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
<<<<<<< HEAD:application/src/test/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigrationTest.kt
        val old = Files.createDirectory(root.resolve("${ProjectMetadata.LEGACY_PROFILE_NAME}"))
        val target = root.resolve(ProjectMetadata.PROFILE_NAME)
=======
        val old = Files.createDirectory(root.resolve("Visual Agent"))
        val target = root.resolve("Danny")
>>>>>>> codex/issue-58-remote-backup:application/src/test/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigrationTest.kt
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
<<<<<<< HEAD:application/src/test/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigrationTest.kt
        val old = Files.createDirectory(root.resolve("${ProjectMetadata.LEGACY_PROFILE_NAME}"))
        val target = root.resolve(ProjectMetadata.PROFILE_NAME)
=======
        val old = Files.createDirectory(root.resolve("Visual Agent"))
        val target = root.resolve("Danny")
>>>>>>> codex/issue-58-remote-backup:application/src/test/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigrationTest.kt
        val database = Files.writeString(old.resolve("visual-agent.db.mv.db"), "synthetic database")

        FileChannel.open(database, WRITE).use { channel ->
            channel.lock().use {
                val error = assertFailsWith<DannyProfileMigrationFailure> { DannyProfileDirectoryMigration().migrate(old, target) }
                assertEquals(DannyProfileMigrationFailure.Kind.LEGACY_RUNNING, error.kind)
<<<<<<< HEAD:application/src/test/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigrationTest.kt
                assertTrue(error.userMessage().startsWith("Close ${ProjectMetadata.LEGACY_PROFILE_NAME}"))
=======
                assertTrue(error.userMessage().startsWith("Close Visual Agent"))
>>>>>>> codex/issue-58-remote-backup:application/src/test/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigrationTest.kt
            }
        }
        assertFalse(Files.exists(target))
        assertEquals("synthetic database", Files.readString(database))
    }

    @Test
<<<<<<< HEAD:application/src/test/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigrationTest.kt
    fun `the database stays locked throughout the profile copy`() {
        val old = Files.createDirectory(root.resolve("server"))
        val database = Files.writeString(old.resolve("visual-agent.db.mv.db"), "db")
        val target = root.resolve("new")
        FileChannel.open(database, WRITE).use { contender ->
            DannyProfileDirectoryMigration { _, _ ->
                assertFailsWith<OverlappingFileLockException> { contender.tryLock()?.close() }
            }.migrate(old, target)
            assertTrue(Files.isDirectory(target))
            contender.tryLock().use { assertTrue(it != null) }
        }
    }

    @Test
    fun `workspace databases are copied as ordinary files even when locked`() {
        val old = Files.createDirectory(root.resolve("server"))
        val workspace = Files.createDirectory(old.resolve("workspace"))
        val foreign = Files.writeString(workspace.resolve("visual-agent.db.mv.db"), "import")
        val target = root.resolve("new")
        FileChannel.open(foreign).use { channel ->
            channel.lock(0L, Long.MAX_VALUE, true).use { DannyProfileDirectoryMigration().migrate(old, target) }
        }
        assertEquals("import", Files.readString(target.resolve(old.relativize(foreign))))
    }

    @Test
    fun `read only directories keep permissions after copying their children`() {
        if (!Files.getFileStore(root).supportsFileAttributeView("posix")) return
        val old = Files.createDirectory(root.resolve("server"))
        val archive = Files.createDirectory(old.resolve("archive"))
        val target = root.resolve("new")
        val copied = target.resolve("archive")
        val writable = Files.getPosixFilePermissions(archive)
        val readOnly = PosixFilePermissions.fromString("r-x------")
        Files.writeString(archive.resolve("item"), "data")
        try {
            Files.setPosixFilePermissions(archive, readOnly)
            DannyProfileDirectoryMigration().migrate(old, target)
            assertEquals("data", Files.readString(copied.resolve("item")))
            assertEquals(readOnly, Files.getPosixFilePermissions(copied))
        } finally {
            Files.setPosixFilePermissions(archive, writable)
            if (Files.exists(copied)) Files.setPosixFilePermissions(copied, writable)
        }
    }

    @Test
    fun `an existing Danny directory without a migration marker is never overwritten`() {
        val old = Files.createDirectory(root.resolve("${ProjectMetadata.LEGACY_PROFILE_NAME}"))
        val target = Files.createDirectory(root.resolve(ProjectMetadata.PROFILE_NAME))
=======
    fun `an existing Danny directory without a migration marker is never overwritten`() {
        val old = Files.createDirectory(root.resolve("Visual Agent"))
        val target = Files.createDirectory(root.resolve("Danny"))
>>>>>>> codex/issue-58-remote-backup:application/src/test/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigrationTest.kt
        Files.writeString(old.resolve("settings"), "old settings")
        val settings = Files.writeString(target.resolve("settings"), "Danny settings")

        val failure = assertFailsWith<DannyProfileMigrationFailure> { DannyProfileDirectoryMigration().migrate(old, target) }
        assertEquals(DannyProfileMigrationFailure.Kind.TARGET_EXISTS, failure.kind)
        assertFalse(failure.userMessage().contains(target.toString()))
        assertEquals("Danny settings", Files.readString(settings))
    }

    @Test
    fun `a terminated process leaves only a private stage that the next launch replaces`() {
<<<<<<< HEAD:application/src/test/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigrationTest.kt
        val old = Files.createDirectory(root.resolve("${ProjectMetadata.LEGACY_PROFILE_NAME}"))
        val target = root.resolve(ProjectMetadata.PROFILE_NAME)
=======
        val old = Files.createDirectory(root.resolve("Visual Agent"))
        val target = root.resolve("Danny")
>>>>>>> codex/issue-58-remote-backup:application/src/test/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigrationTest.kt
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
<<<<<<< HEAD:application/src/test/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigrationTest.kt
        val old = Files.createDirectory(root.resolve("${ProjectMetadata.LEGACY_PROFILE_NAME}"))
        val target = root.resolve(ProjectMetadata.PROFILE_NAME)
=======
        val old = Files.createDirectory(root.resolve("Visual Agent"))
        val target = root.resolve("Danny")
>>>>>>> codex/issue-58-remote-backup:application/src/test/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigrationTest.kt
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
