/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/** Keeps the text readable by moving actions underneath it when the panel is narrow. */
@Composable
internal fun EntryWithActions(
    actionCount: Int,
    leading: (@Composable () -> Unit)? = null,
    body: @Composable () -> Unit,
    actions: @Composable () -> Unit,
) {
    val textWidth =
        with(LocalDensity.current) {
            MaterialTheme.typography.bodyMedium.fontSize
                .toDp()
        } * 8
    val inlineWidth = textWidth + (34 * actionCount + 4).dp + if (leading == null) 0.dp else 24.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stackActions = maxWidth < inlineWidth
        val actionRow: @Composable () -> Unit = {
            FlowRow(
                modifier = if (stackActions) Modifier.fillMaxWidth() else Modifier,
                horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                content = { actions() },
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                leading?.invoke()
                Column(Modifier.weight(1f)) { body() }
                if (!stackActions) actionRow()
            }
            if (stackActions) actionRow()
        }
    }
}
