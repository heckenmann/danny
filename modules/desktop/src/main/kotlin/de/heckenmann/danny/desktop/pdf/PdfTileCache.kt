/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import de.heckenmann.danny.protocol.PdfTileRequest

/** Per-document raster cache. The transferred byte arrays must not be modified after insertion. */
internal class PdfTileCache(
    private val byteBudget: Int = 16 * 1024 * 1024,
    private val entryBudget: Int = 128,
) {
    private val entries = LinkedHashMap<PdfTileRequest, ByteArray>(16, 0.75f, true)
    private var bytesUsed = 0L

    init {
        require(byteBudget > 0 && entryBudget > 0)
    }

    /** Looks up only an exact page, scale and tile position, promoting it to most recently used. */
    @Synchronized
    operator fun get(request: PdfTileRequest): ByteArray? = entries[request]

    /** Takes ownership of one tile, evicting old tiles before the operation returns. */
    @Synchronized
    fun put(
        request: PdfTileRequest,
        pixels: ByteArray,
    ) {
        require(pixels.size == request.byteCount)
        if (pixels.size > byteBudget) return
        bytesUsed -= entries.put(request, pixels)?.size ?: 0
        bytesUsed += pixels.size
        val iterator = entries.values.iterator()
        while (bytesUsed > byteBudget || entries.size > entryBudget) {
            bytesUsed -= iterator.next().size
            iterator.remove()
        }
    }

    /** Clears raster data when a document is closed or replaced. */
    @Synchronized
    fun clear() {
        entries.clear()
        bytesUsed = 0
    }
}
