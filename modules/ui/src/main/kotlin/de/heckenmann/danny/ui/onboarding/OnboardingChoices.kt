/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.onboarding

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ListItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import de.heckenmann.danny.ui.components.VerticalScrollViewport

/** Displays choices in a bounded, independently scrolling selection list. */
@Composable
internal fun <T> OnboardingChoices(
    choices: List<T>,
    selected: T?,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    maxHeight: Dp,
    scrollbarLabel: String,
) {
    val state = rememberLazyListState()
    VerticalScrollViewport(rememberScrollbarAdapter(state), scrollbarLabel, Modifier.heightIn(max = maxHeight)) {
        LazyColumn(Modifier.fillMaxWidth().selectableGroup(), state = state) {
            items(choices) { choice ->
                val checked = choice == selected
                ListItem(
                    leadingContent = { RadioButton(checked, onClick = null) },
                    modifier = Modifier.selectable(checked, role = Role.RadioButton) { onSelect(choice) },
                ) { Text(label(choice)) }
            }
        }
    }
}
