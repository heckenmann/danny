/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.config

import de.heckenmann.danny.protocol.ProjectMetadata
import net.harawata.appdirs.impl.UnixAppDirs
import org.junit.jupiter.api.io.TempDir
import org.springframework.mock.env.MockEnvironment
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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
    fun `protects default config and data roots`() {
        val data = isolatedData.resolve("data")
        val config = isolatedData.resolve("config")
        val appDirs = UnixAppDirs(mapOf("XDG_DATA_HOME" to data.toString(), "XDG_CONFIG_HOME" to config.toString()))

        assertEquals(
            setOf(
                data.resolve(ProjectMetadata.PROFILE_NAME),
                config.resolve(ProjectMetadata.PROFILE_NAME),
            ),
            ServerDataPathResolver.protectedDefaultProfileRoots(appDirs),
        )
    }

    @Test
    fun `windows appdirs root gets a dedicated server namespace`() {
        assertEquals(
            Path.of("/windows/local/${ProjectMetadata.PROFILE_NAME}/server").toAbsolutePath().normalize(),
            ServerDataPathResolver.serverDataRoot("/windows/local/${ProjectMetadata.PROFILE_NAME}"),
        )
    }

    @Test
    fun `macos appdirs root gets a dedicated server namespace`() {
        assertEquals(
            Path.of("/Users/alice/Library/Application Support/${ProjectMetadata.PROFILE_NAME}/server").toAbsolutePath().normalize(),
            ServerDataPathResolver.serverDataRoot("/Users/alice/Library/Application Support/${ProjectMetadata.PROFILE_NAME}"),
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
