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

/** Verifies that the Danny profile stays outside grants and terminal mounts. */
class DannyProtectedDirectoryPolicyTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun `denies the current profile but allows an unrelated project`() {
        val profiles = Files.createDirectory(temp.resolve("profiles")).toRealPath()
        val current = profiles.resolve(ProjectMetadata.PROFILE_NAME)
        val policy = DannyProtectedDirectoryPolicy(current.resolve("server"), setOf(current))
        val currentServer = Files.createDirectories(current.resolve("server"))
        val project = Files.createDirectory(temp.resolve("project")).toRealPath()

        listOf(profiles, current, currentServer).forEach {
            assertFailsWith<IllegalArgumentException> { policy.requireGrantable(it) }
        }
        policy.requireGrantable(project)
        assertEquals(mapOf(project to project), policy.terminalRuntimeSources(listOf(currentServer, project)))
    }
}
