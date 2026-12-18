/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.workspace.rail
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.AppIdentity
import de.heckenmann.danny.ui.application.ComposeApplicationLogo
import de.heckenmann.danny.ui.components.ActionTooltip
import de.heckenmann.danny.ui.workspace.*
import de.heckenmann.danny.ui.workspace.interaction.*
import de.heckenmann.danny.ui.workspace.panels.*
import de.heckenmann.danny.ui.workspace.rail.*

/** Displays the non-interactive application identity without shifting the header during loading. */
@Composable
internal fun ComposeWorkspaceBrand() {
    ActionTooltip(description = AppIdentity.DISPLAY_NAME) {
        ComposeApplicationLogo(Modifier.size(40.dp))
    }
}
