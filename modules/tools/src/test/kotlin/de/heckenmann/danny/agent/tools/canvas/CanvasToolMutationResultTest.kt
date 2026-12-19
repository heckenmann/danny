/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.canvas

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasToolMutationResultTest {
    @Test
    fun `visible changes ignore layer names and selection state`() {
        val before = snapshot(displayName = "Old", selected = "0")
        val renamed = snapshot(displayName = "New", selected = "1")

        assertFalse(CanvasToolMutationResult.visibleContentChanged(before, renamed))
    }

    @Test
    fun `drawing content and order changes are visible`() {
        val before = snapshot(x = 10)
        val moved = snapshot(x = 12)

        assertTrue(CanvasToolMutationResult.visibleContentChanged(before, moved))
    }

    private fun snapshot(
        x: Int = 10,
        displayName: String = "Layer",
        selected: String = "0",
    ) =
        """{"selectedFigureIndices":[$selected],"figures":[{"id":"figure-1","type":"rectangle","x":$x,"y":0,"width":10,"height":10,"displayName":"$displayName"}]}"""
}
