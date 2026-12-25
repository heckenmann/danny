/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceFileRead
import io.mockk.every
import io.mockk.mockk

/** A managed image whose first range lets the test block and observe workspace I/O. */
internal fun slowCanvasImageWorkspace(read: () -> ByteArray): WorkspaceFilePort =
    mockk<WorkspaceFilePort>().also { workspace ->
        every { workspace.listFiles() } returns
            listOf(WorkspaceFile("slow-image", "imports/slow.png", "slow.png", "image/png", 1, null, "now", "now"))
        every { workspace.openFileRead("slow-image") } returns WorkspaceFileRead("slow-ticket", 1)
        every { workspace.closeFileRead("slow-ticket") } returns Unit
        // Model a slow first range; Compose must remain interactive even if that range ends early.
        every { workspace.readFileRange("slow-ticket", 0, 1) } answers { read() }
    }
