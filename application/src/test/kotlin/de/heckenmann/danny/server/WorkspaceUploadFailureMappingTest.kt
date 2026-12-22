/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.workspace.StagedFileWriteException
import de.heckenmann.danny.workspace.StagedFileWriteFailure
import org.junit.jupiter.api.Test
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Checks that known import failures produce distinct, path-free messages for the desktop. */
class WorkspaceUploadFailureMappingTest {
    @Test
    fun `known staged transfer failures tell the user what to fix`() {
        val errors = StagedFileWriteFailure.entries.map { StagedFileWriteException(it).toWorkspaceUploadFailure() }
        assertEquals(
            listOf(
                "Not enough free space",
                "File transfer ended early",
                "File integrity check failed",
                "Could not safely publish the file",
            ),
            errors.map { it.summary },
        )
        assertTrue(errors.all { it.retryable && it.detail.isNotBlank() })
        val unavailable = StagedFileWriteException(StagedFileWriteFailure.DESTINATION_UNAVAILABLE).toWorkspaceUploadFailure()
        assertTrue("hard links" in unavailable.detail)
    }

    @Test
    fun `unknown IO and destination collision errors omit the underlying details`() {
        val marker = "raw-server-detail"
        val collision = FileAlreadyExistsException(marker).toWorkspaceUploadFailure()
        val unknown = IOException(marker).toWorkspaceUploadFailure()
        assertEquals("Destination file already exists", collision.summary)
        assertEquals("Could not import the file", unknown.summary)
        assertFalse(listOf(collision, unknown).any { it.message.orEmpty().contains(marker) })
    }
}
