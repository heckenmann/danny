/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class InMemoryCanvasLayoutValidationTest {
    @Test
    fun `layout validation checks the requested revision and does not mutate the canvas`() =
        withCanvasService { service, _ ->
            val snapshot = service.drawRect(0.0, 0.0, 100.0, 60.0, "#ffffff", null)
            val request = CanvasLayoutValidationRequest(expectedRevision = snapshot.revision, documentId = snapshot.documentId)

            val report = service.validateLayout(request)

            assertEquals(snapshot.revision, report.revision)
            assertEquals(snapshot.documentId, report.documentId)
            assertEquals(snapshot, service.snapshot())
            assertFailsWith<IllegalArgumentException> { service.validateLayout(request.copy(expectedRevision = snapshot.revision - 1)) }
            assertFailsWith<IllegalArgumentException> { service.validateLayout(request.copy(documentId = "other-document")) }
            assertEquals(snapshot, service.snapshot())
        }
}
