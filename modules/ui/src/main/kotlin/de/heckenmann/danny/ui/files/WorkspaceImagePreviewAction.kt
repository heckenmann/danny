/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.modal.ComposeModalRequester

/** Creates the action that opens the managed image preview modal. */
internal fun workspaceImagePreviewAction(
    files: WorkspaceFilePort,
    modalRequester: ComposeModalRequester,
): (WorkspaceFile) -> Unit =
    { file ->
        modalRequester.request(workspaceImagePreviewModal(file, files))
    }
