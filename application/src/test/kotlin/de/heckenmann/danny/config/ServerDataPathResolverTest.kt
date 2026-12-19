/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.config

import de.heckenmann.danny.protocol.ProjectMetadata
import net.harawata.appdirs.impl.UnixAppDirs
import org.h2.jdbcx.JdbcDataSource
import org.junit.jupiter.api.io.TempDir
import org.springframework.mock.env.MockEnvironment
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Verifies server data path precedence and platform-default shape. */
class ServerDataPathResolverTest {
    @TempDir
    lateinit var isolatedData: Path

    @Test
    fun `explicit database path has precedence over server data root`() {
        val environment =
            MockEnvironment()
                .withProperty("danny.db.path", "/tmp/explicit/agent.db")
                .withProperty("danny.server.data-root", "/tmp/server-root")

        assertEquals("/tmp/explicit/agent.db", ServerDataPathResolver.databasePath(environment))
    }

    @Test
    fun `explicit database path resolves its parent as the server data root`() {
        val environment = MockEnvironment().withProperty("danny.db.path", "/tmp/explicit/agent.db")

        assertEquals(Path.of("/tmp/explicit"), ServerDataPathResolver.serverDataRoot(environment))
    }

    @Test
    fun `configured server data root is exposed independently from database naming`() {
        val serverRoot = Files.createTempDirectory("danny-server-root")
        val environment = MockEnvironment().withProperty("danny.server.data-root", serverRoot.toString())

        assertEquals(serverRoot, ServerDataPathResolver.serverDataRoot(environment))
    }

    @Test
    fun `server data root determines database file when no database override exists`() {
        val serverRoot = Files.createTempDirectory("danny-server-root")
        val environment = MockEnvironment().withProperty("danny.server.data-root", serverRoot.toString())

        assertEquals(serverRoot.resolve("danny.db").toString(), ServerDataPathResolver.databasePath(environment))
    }

    @Test
    fun `relative explicit paths are rejected instead of becoming CWD dependent`() {
        assertFailsWith<IllegalArgumentException> {
            ServerDataPathResolver.databasePath(MockEnvironment().withProperty("danny.db.path", "data/agent.db"))
        }
        assertFailsWith<IllegalArgumentException> {
            ServerDataPathResolver.databasePath(
                MockEnvironment().withProperty("danny.server.data-root", "data/server"),
            )
        }
    }

    @Test
    fun `in-memory h2 override remains available for tests`() {
        assertEquals(
            "jdbc:h2:mem:test",
            ServerDataPathResolver.databasePath(
                MockEnvironment().withProperty("danny.db.path", "jdbc:h2:mem:test"),
            ),
        )
    }

    @Test
    fun `default server data root is absolute and isolated below a server directory`() {
        val root = ServerDataPathResolver.defaultServerDataRoot()

        assertTrue(root.isAbsolute)
        assertEquals("server", root.fileName.toString())
    }

    @Test
    fun `linux appdirs honors XDG data home`() {
        val xdgDataHome = Files.createTempDirectory("danny-xdg-data")
        val appDirs = UnixAppDirs(mapOf("XDG_DATA_HOME" to xdgDataHome.toString(), "HOME" to "/unused"))

        assertEquals(
            xdgDataHome.resolve("${ProjectMetadata.PROFILE_NAME}/server").toAbsolutePath().normalize(),
            ServerDataPathResolver.defaultServerDataRoot(appDirs),
        )
    }

    @Test
    fun `linux appdirs falls back to home local share when XDG data home is missing`() {
        val appDirs = UnixAppDirs(emptyMap())
        val home = Path.of(System.getProperty("user.home"))

        assertEquals(
            home.resolve(".local/share/${ProjectMetadata.PROFILE_NAME}/server").toAbsolutePath().normalize(),
            ServerDataPathResolver.defaultServerDataRoot(appDirs),
        )
    }

    @Test
    fun `resolving first startup migrates a real H2 profile without recopying on restart`() {
        val appDirs = UnixAppDirs(mapOf("XDG_DATA_HOME" to isolatedData.toString()))
        val oldRoot = Files.createDirectories(isolatedData.resolve("${ProjectMetadata.LEGACY_PROFILE_NAME}/server"))
        val oldDb = oldRoot.resolve("visual-agent.db")
        sampleDatabase(oldDb).connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.execute("CREATE TABLE sample (value_text VARCHAR(40))")
                statement.executeUpdate("INSERT INTO sample VALUES ('legacy')")
            }
        }

        val env = MockEnvironment()
        val current = Path.of(ServerDataPathResolver.databasePath(env, appDirs))
        assertEquals(isolatedData.resolve("${ProjectMetadata.PROFILE_NAME}/server/danny.db"), current)
        assertEquals("legacy", readValue(current))
        sampleDatabase(current).connection.use { connection ->
            connection.createStatement().use { it.executeUpdate("UPDATE sample SET value_text = 'Danny'") }
        }
        assertEquals(current.toString(), ServerDataPathResolver.databasePath(env, appDirs))
        assertEquals(ProjectMetadata.PROFILE_NAME, readValue(current))
        assertEquals("legacy", readValue(oldDb))
    }

    @Test
    fun `explicit server root does not migrate a legacy default profile`() {
        val appDirs = UnixAppDirs(mapOf("XDG_DATA_HOME" to isolatedData.toString()))
        Files.createDirectories(isolatedData.resolve("${ProjectMetadata.LEGACY_PROFILE_NAME}/server"))
        val override = isolatedData.resolve("custom")
        val env = MockEnvironment().withProperty("danny.server.data-root", override.toString())

        assertEquals(override.resolve("danny.db").toString(), ServerDataPathResolver.databasePath(env, appDirs))
        assertFalse(Files.exists(isolatedData.resolve(ProjectMetadata.PROFILE_NAME)))
    }

    private fun sampleDatabase(path: Path): JdbcDataSource {
        val database = JdbcDataSource()
        database.setURL("jdbc:h2:file:$path;DB_CLOSE_ON_EXIT=FALSE")
        return database
    }

    private fun readValue(path: Path): String =
        sampleDatabase(path).connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT value_text FROM sample").use { rows ->
                    assertTrue(rows.next())
                    rows.getString(1)
                }
            }
        }

    @Test
    fun `protects current and legacy default config and data roots`() {
        val data = isolatedData.resolve("data")
        val config = isolatedData.resolve("config")
        val appDirs = UnixAppDirs(mapOf("XDG_DATA_HOME" to data.toString(), "XDG_CONFIG_HOME" to config.toString()))

        assertEquals(
            setOf(
                data.resolve(ProjectMetadata.PROFILE_NAME),
                data.resolve(ProjectMetadata.LEGACY_PROFILE_NAME),
                config.resolve(ProjectMetadata.PROFILE_NAME),
                config.resolve(ProjectMetadata.LEGACY_PROFILE_NAME),
            ),
            ServerDataPathResolver.protectedDefaultProfileRoots(appDirs),
        )
    }

    @Test
    fun `windows appdirs root gets a dedicated server namespace`() {
        assertEquals(
            Path.of("/windows/local/${ProjectMetadata.LEGACY_PROFILE_NAME}/server").toAbsolutePath().normalize(),
            ServerDataPathResolver.serverDataRoot("/windows/local/${ProjectMetadata.LEGACY_PROFILE_NAME}"),
        )
    }

    @Test
    fun `macos appdirs root gets a dedicated server namespace`() {
        assertEquals(
            Path.of("/Users/alice/Library/Application Support/${ProjectMetadata.LEGACY_PROFILE_NAME}/server").toAbsolutePath().normalize(),
            ServerDataPathResolver.serverDataRoot("/Users/alice/Library/Application Support/${ProjectMetadata.LEGACY_PROFILE_NAME}"),
        )
    }

    @Test
    fun `default path does not implicitly reuse repository local legacy data`() {
        val legacyPath =
            Path
                .of(System.getProperty("user.dir"))
                .resolve("data/danny.db")
                .toAbsolutePath()
                .normalize()

        assertNotEquals(legacyPath, Path.of(ServerDataPathResolver.databasePath(MockEnvironment())))
    }
}
