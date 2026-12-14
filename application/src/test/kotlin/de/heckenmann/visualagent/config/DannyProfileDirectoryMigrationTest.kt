package de.heckenmann.visualagent.config

import org.junit.jupiter.api.io.TempDir
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.WRITE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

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
                assertFailsWith<IllegalStateException> { DannyProfileDirectoryMigration().migrate(old, target) }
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

        assertFailsWith<IllegalStateException> { DannyProfileDirectoryMigration().migrate(old, target) }
        assertEquals("Danny settings", Files.readString(settings))
    }
}
