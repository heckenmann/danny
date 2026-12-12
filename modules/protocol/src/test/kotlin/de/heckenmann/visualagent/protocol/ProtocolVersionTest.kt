package de.heckenmann.visualagent.protocol

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

/** Verifies that protocol compatibility has one centrally owned version. */
class ProtocolVersionTest {
    @Test
    fun `current protocol version is v8`() {
        assertEquals("v8", ProtocolVersion.CURRENT)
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
