/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.workspace.interaction
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalWindowInfo
import de.heckenmann.danny.ui.conversation.input.ComposerEscapeKey
import de.heckenmann.danny.ui.conversation.input.LocalComposerEscapeKey
import de.heckenmann.danny.ui.workspace.*
import de.heckenmann.danny.ui.workspace.interaction.*
import de.heckenmann.danny.ui.workspace.panels.*
import de.heckenmann.danny.ui.workspace.rail.*

/** Observes Escape across workspace focus changes without handling it globally. */
@Composable
internal fun ComposerEscapeTracking(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // A release in another window never reaches this tracker.
    val key = remember(LocalWindowInfo.current.isWindowFocused) { ComposerEscapeKey() }
    CompositionLocalProvider(LocalComposerEscapeKey provides key) {
        Box(
            modifier =
                modifier.onPreviewKeyEvent { event ->
                    key.observe(event)
                    false
                },
        ) {
            content()
        }
    }
}
