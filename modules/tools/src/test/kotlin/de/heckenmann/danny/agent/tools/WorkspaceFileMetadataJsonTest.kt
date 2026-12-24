/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.ToolWorkspaceFile
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class WorkspaceFileMetadataJsonTest {
    @Test
    fun `unknown content metadata is not presented as a verified type`() {
        val file =
            ToolWorkspaceFile(
                id = "id",
                relativePath = "large.bin",
                originalName = "large.bin",
                mimeType = "application/octet-stream",
                sizeBytes = 100,
                sha256 = null,
                hasExtractedText = false,
                importedAt = Instant.EPOCH,
                updatedAt = Instant.EPOCH,
            )
        val json = workspaceFileJson(file)
        assertEquals(JsonNull, json["mimeType"])
        assertEquals(JsonNull, json["sha256"])
        assertFalse(json.getValue("contentMetadataComplete").jsonPrimitive.boolean)
    }
}
