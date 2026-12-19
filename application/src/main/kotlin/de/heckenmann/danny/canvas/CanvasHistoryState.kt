/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

internal fun CanvasSnapshot.historyCopy() =
    copy(selectedFigureIndices = emptySet(), canUndo = false, canRedo = false, viewRequests = emptyList())
