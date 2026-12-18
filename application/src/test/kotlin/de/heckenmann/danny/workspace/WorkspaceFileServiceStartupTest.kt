/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Test
import java.nio.file.Files
import kotlin.test.assertTrue

class WorkspaceFileServiceStartupTest {
    @Test
    fun `workspace root is created when the file service starts`() {
        val dataRoot = Files.createTempDirectory("workspace-service-startup").resolve("server-data")
        val service = WorkspaceFileService(FakeWorkspaceFileStore(), dataRoot.resolve("danny.db").toString())

        assertTrue(Files.isDirectory(dataRoot.resolve("workspace")))
        assertTrue(Files.isDirectory(service.workspaceRoot()))
    }
}
