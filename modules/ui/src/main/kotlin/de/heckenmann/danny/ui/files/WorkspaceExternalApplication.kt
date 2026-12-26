/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.runtime.staticCompositionLocalOf
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import java.nio.file.Path

/** Result of explicit user interaction with the desktop application chooser. */
enum class WorkspaceExternalOpenResult {
    OPENED,
    CANCELLED,
    NO_COMPATIBLE_APPLICATION,
}

/** Desktop-only application chooser. Implementations must not install apps or change defaults. */
fun interface WorkspaceExternalApplication {
    /** Chooses and opens a client-local file after confirmation. The caller runs this off the UI thread. */
    suspend fun chooseAndOpen(
        file: Path,
        modalRequester: ComposeModalRequester,
    ): WorkspaceExternalOpenResult
}

/** Desktop hosts inject the platform chooser; other hosts omit the action. */
val LocalWorkspaceExternalApplication = staticCompositionLocalOf<WorkspaceExternalApplication?> { null }
