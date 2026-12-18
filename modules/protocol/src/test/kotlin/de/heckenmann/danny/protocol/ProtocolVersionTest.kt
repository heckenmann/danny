/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

/** Verifies that protocol compatibility has one centrally owned version. */
class ProtocolVersionTest {
    @Test
    fun `current protocol version is v9`() {
        assertEquals("v9", ProtocolVersion.CURRENT)
    }

    @Test
    fun `canvas style and stacking edits round trip through the wire contract`() {
        val edit =
            CanvasEdit(
                revision = 12,
                documentId = "document-1",
                selectionIds = setOf("figure-1"),
                styleChanges =
                    listOf(
                        CanvasFigureStyleEdit("figure-1", color = "#AABBCC", strokeColor = "#112233", updateStrokeColor = true),
                    ),
                stackingAction = CanvasStackingAction.BRING_TO_FRONT,
            )

        assertEquals(edit, Json.decodeFromString<CanvasEdit>(Json.encodeToString(edit)))
    }

    @Test
    fun `canvas layer move round trips its stable insertion anchor`() {
        val edit =
            CanvasEdit(
                revision = 13,
                documentId = "document-2",
                selectionIds = setOf("figure-1", "figure-2"),
                layerMove = CanvasLayerMove(beforeFigureId = "figure-3"),
            )

        assertEquals(edit, Json.decodeFromString<CanvasEdit>(Json.encodeToString(edit)))
    }

    @Test
    fun `canvas layer name edits round trip stable IDs and clearing`() {
        val edit =
            CanvasEdit(
                revision = 14,
                documentId = "document-3",
                nameChanges = listOf(CanvasFigureNameEdit("figure-1", "Title"), CanvasFigureNameEdit("figure-2")),
            )

        assertEquals(edit, Json.decodeFromString<CanvasEdit>(Json.encodeToString(edit)))
    }

    @Test
    fun `error categories are stable`() {
        assertEquals(
            setOf(
                ProtocolErrorCode.INCOMPATIBLE_PROTOCOL,
                ProtocolErrorCode.NOT_READY,
                ProtocolErrorCode.CANCELLED,
                ProtocolErrorCode.CONNECTION_LOST,
                ProtocolErrorCode.OPERATION_FAILED,
            ),
            ProtocolErrorCode.entries.toSet(),
        )
    }
}
