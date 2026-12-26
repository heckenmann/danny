/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import java.nio.file.Path
import kotlin.test.assertEquals

/** Keeps application discovery and final confirmation separate in the workspace picker. */
class WorkspaceApplicationChoicesTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `opening requires choosing and confirming a listed application`() {
        val first = WorkspaceApplicationChoice.Associated("sample-reader", "Sample Reader")
        val second = WorkspaceApplicationChoice.Associated("sample-viewer", "Sample Viewer")
        val decisions = mutableListOf<WorkspaceApplicationChoice?>()
        var selected by mutableStateOf<WorkspaceApplicationChoice?>(null)
        compose.setContent {
            MaterialTheme {
                WorkspaceApplicationChoices("report.txt", listOf(first, second), selected, { selected = it }, {}, { decisions.add(it) })
            }
        }

        compose.onNodeWithText("report.txt").assertExists()
        compose.onNodeWithText("Open copy").assertIsNotEnabled()
        compose.onNodeWithText("Sample Viewer").performClick()
        compose.runOnIdle { assertEquals(emptyList(), decisions) }
        compose.onNodeWithText("Open copy").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(second, decisions.single()) }
    }

    @Test
    fun `native browsing can supply an application when no association exists`() {
        val picked = WorkspaceApplicationChoice.Local(Path.of("Sample Viewer"))
        val decisions = mutableListOf<WorkspaceApplicationChoice?>()
        var selected by mutableStateOf<WorkspaceApplicationChoice?>(null)
        compose.setContent {
            MaterialTheme {
                WorkspaceApplicationChoices("report.txt", emptyList(), selected, {}, { selected = picked }, { decisions.add(it) })
            }
        }

        compose.onNodeWithText("Open copy").assertIsNotEnabled()
        compose.onNodeWithText("Browse for an application…").performClick()
        compose.onNodeWithText("Sample Viewer").assertExists()
        compose.runOnIdle { assertEquals(emptyList(), decisions) }
        compose.onNodeWithText("Open copy").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(picked, decisions.single()) }
    }

    @Test
    fun `cancelling never confirms an already selected application`() {
        val application = WorkspaceApplicationChoice.Associated("sample-reader", "Sample Reader")
        val decisions = mutableListOf<WorkspaceApplicationChoice?>()
        compose.setContent {
            MaterialTheme {
                WorkspaceApplicationChoices("report.txt", listOf(application), application, {}, {}, { decisions.add(it) })
            }
        }

        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(listOf<WorkspaceApplicationChoice?>(null), decisions) }
    }
}
