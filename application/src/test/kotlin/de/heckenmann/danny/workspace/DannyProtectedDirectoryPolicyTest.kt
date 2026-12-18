/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.ProjectMetadata
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Verifies that a migrated profile and its retained source stay outside grants and terminal mounts. */
class DannyProtectedDirectoryPolicyTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun `denies legacy and current profiles but allows an unrelated project`() {
        val profiles = Files.createDirectory(temp.resolve("profiles")).toRealPath()
        val legacy = profiles.resolve("${ProjectMetadata.LEGACY_PROFILE_NAME}")
        val current = profiles.resolve(ProjectMetadata.PROFILE_NAME)
        val policy = DannyProtectedDirectoryPolicy(current.resolve("server"), setOf(legacy, current))
        val legacyServer = Files.createDirectories(legacy.resolve("server"))
        val legacyCredentials = Files.createDirectory(legacyServer.resolve("credentials"))
        val currentServer = Files.createDirectories(current.resolve("server"))
        val project = Files.createDirectory(temp.resolve("project")).toRealPath()

        listOf(profiles, legacy, legacyServer, legacyCredentials, current, currentServer).forEach {
            assertFailsWith<IllegalArgumentException> { policy.requireGrantable(it) }
        }
        policy.requireGrantable(project)
        assertEquals(mapOf(project to project), policy.terminalRuntimeSources(listOf(legacyServer, currentServer, project)))
    }
}
