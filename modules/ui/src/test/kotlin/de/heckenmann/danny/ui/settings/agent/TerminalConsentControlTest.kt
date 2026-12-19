/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.settings.agent

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.heckenmann.danny.protocol.TerminalConsentPort
import de.heckenmann.danny.protocol.TerminalConsentSnapshot
import de.heckenmann.danny.ui.modal.ComposeModal
import de.heckenmann.danny.ui.modal.ComposeModalHost
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.assertEquals

class TerminalConsentControlTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `unavailable modes cannot be selected`() {
        val changes = mutableListOf<String>()
        setModalContent { requester ->
            TerminalConsentControl("server", TerminalConsentSnapshot(false, false, "Server account", emptyList()), false, null, requester) {
                changes.add(it)
            }
        }

        compose.onNodeWithText("Access mode").assertIsNotEnabled()
        compose.onNodeWithText("Disabled").assertIsDisplayed()
        compose.onNodeWithText("Enable terminal").assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList(), changes) }
    }

    @Test
    fun `terminal activation requires fresh acceptance of the risks`() {
        val changes = mutableListOf<String>()
        setModalContent { requester ->
            TerminalConsentControl("server", TerminalConsentSnapshot(false, true, "Server account", emptyList()), false, null, requester) {
                changes.add(it)
            }
        }

        fun openDialog() {
            compose.onNodeWithText("Access mode").performClick()
            compose.onNodeWithText("Sandboxed").performClick()
        }
        val confirm = compose.onNodeWithText("Enable terminal")
        val acceptance = compose.onNodeWithText("I understand and accept the risks.")

        openDialog()
        confirm.assertIsNotEnabled()
        acceptance.performClick()
        compose.onNodeWithText("Cancel").performClick()

        openDialog()
        confirm.assertIsNotEnabled()
        acceptance.performClick()
        confirm.performClick()

        compose.runOnIdle { assertEquals(listOf("Sandboxed"), changes) }
    }

    @Test
    fun `settings reflect saved consent and recover from a failed opt in`() {
        val changes = CopyOnWriteArrayList<Boolean>()
        val savedConsent = AtomicBoolean(false)
        val failFirst = AtomicBoolean(true)
        val port =
            object : TerminalConsentPort {
                override fun snapshot() = TerminalConsentSnapshot(savedConsent.get(), true, "Server account", listOf("Project (read only)"))

                override fun setEnabled(enabled: Boolean): TerminalConsentSnapshot {
                    changes.add(enabled)
                    check(!failFirst.getAndSet(false)) { "Temporary save failure" }
                    savedConsent.set(enabled)
                    return snapshot()
                }
            }

        setModalContent { requester ->
            TerminalConsentSettings("server", port, requester)
        }

        val dropdown = compose.onNodeWithText("Access mode")

        fun waitForMode(mode: String) {
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodes(hasText(mode) and isEnabled()).fetchSemanticsNodes().size == 1
            }
        }

        fun confirmEnable() {
            dropdown.performClick()
            compose.onNodeWithText("Sandboxed").performClick()
            compose.onNodeWithText("Project (read only)").assertIsDisplayed()
            compose.onNodeWithText("I understand and accept the risks.").performClick()
            compose.onNodeWithText("Enable terminal").performClick()
        }

        waitForMode("Disabled")
        confirmEnable()
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("Operation failed").fetchSemanticsNodes().isNotEmpty()
        }
        waitForMode("Disabled")
        assertEquals(listOf(true), changes.toList())

        confirmEnable()
        waitForMode("Sandboxed")
        compose.onNodeWithText("Operation failed").assertDoesNotExist()
        dropdown.performClick()
        compose.onNodeWithText("Disabled").performClick()
        waitForMode("Disabled")
        compose.onNodeWithText("Enable terminal").assertDoesNotExist()
        assertEquals(listOf(true, true, false), changes.toList())
    }

    private fun setModalContent(content: @Composable (ComposeModalRequester) -> Unit) {
        compose.setContent {
            var modal by remember { mutableStateOf<ComposeModal?>(null) }
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    content(ComposeModalRequester { modal = it })
                    ComposeModalHost(modal, onDismiss = { modal = null })
                }
            }
        }
    }
}
