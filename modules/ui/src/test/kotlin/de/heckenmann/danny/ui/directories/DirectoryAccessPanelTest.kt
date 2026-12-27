/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.directories

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.heckenmann.danny.protocol.ClientDirectoryCapabilityRegistration
import de.heckenmann.danny.protocol.ClientDirectoryGrantAdministrationPort
import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.protocol.DirectoryGrantAdministrationPort
import de.heckenmann.danny.protocol.DirectoryGrantOrigin
import de.heckenmann.danny.protocol.DirectoryGrantView
import de.heckenmann.danny.ui.CompletionIdlingResource
import de.heckenmann.danny.ui.awaitCompletion
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.test.assertTrue

/** Verifies that the directory grant panel exposes local folders and access choices. */
class DirectoryAccessPanelTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `panel renders local folder and access descriptions`() {
        val directoryAccess = mockk<DirectoryGrantAdministrationPort>(relaxed = true)
        val grantsLoaded = CompletionIdlingResource("directory grants")
        every { directoryAccess.listGrants() } answers {
            grantsLoaded.complete()
            listOf(
                DirectoryGrantView(
                    "grant",
                    "Documents",
                    DirectoryGrantOrigin.SERVER,
                    "Application server",
                    DirectoryAccessMode.READ_ONLY,
                    "/srv/documents",
                    true,
                    null,
                ),
            )
        }
        composeTestRule.awaitCompletion(grantsLoaded) {
            composeTestRule.setContent {
                MaterialTheme {
                    DirectoryAccessPanel(
                        directoryAccess,
                        mockk<ClientDirectoryGrantAdministrationPort>(relaxed = true),
                        ComposeModalRequester { },
                    )
                }
            }
        }
        composeTestRule.onNodeWithContentDescription("Browse local directories").assertExists()
        composeTestRule.onNodeWithText("Application server").assertDoesNotExist()
        assertTrue(composeTestRule.onAllNodesWithText("Documents").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `access selector renders both permission levels`() {
        composeTestRule.setContent {
            MaterialTheme {
                Column {
                    DirectoryAccessModeSelector(DirectoryAccessMode.READ_ONLY) { }
                }
            }
        }

        composeTestRule.onNodeWithText("Read and write").performClick()
        assertTrue(composeTestRule.onAllNodesWithText("Read only").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `panel edits an existing grant without offering remote directories`() {
        val directoryAccess = mockk<DirectoryGrantAdministrationPort>(relaxed = true)
        val grant =
            DirectoryGrantView(
                "grant",
                "Documents",
                DirectoryGrantOrigin.SERVER,
                "Application server",
                DirectoryAccessMode.READ_ONLY,
                "/srv/documents",
                true,
                null,
            )
        val grantsLoaded = CompletionIdlingResource("directory grants")
        every { directoryAccess.listGrants() } answers {
            grantsLoaded.complete()
            listOf(grant)
        }
        every { directoryAccess.updateGrant("grant", "Documents", DirectoryAccessMode.READ_ONLY) } returns grant

        composeTestRule.awaitCompletion(grantsLoaded) {
            composeTestRule.setContent {
                MaterialTheme {
                    DirectoryAccessPanel(
                        directoryAccess,
                        mockk<ClientDirectoryGrantAdministrationPort>(relaxed = true),
                        ComposeModalRequester { },
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("Application server").assertDoesNotExist()
        composeTestRule.onAllNodesWithText("Save changes").get(0).performClick()
    }

    @Test
    fun `a legacy grant with no known root stays unavailable until the folder is reselected`() {
        val directoryAccess = mockk<DirectoryGrantAdministrationPort>()
        val clientAccess = mockk<ClientDirectoryGrantAdministrationPort>()
        val grantsLoaded = CompletionIdlingResource("legacy grants")
        every { directoryAccess.listGrants() } answers {
            grantsLoaded.complete()
            listOf(
                DirectoryGrantView(
                    "legacy-grant",
                    "Legacy folder",
                    DirectoryGrantOrigin.CLIENT,
                    "Previous client",
                    DirectoryAccessMode.READ_ONLY,
                    null,
                    false,
                    null,
                ),
            )
        }
        composeTestRule.awaitCompletion(grantsLoaded) {
            composeTestRule.setContent {
                MaterialTheme {
                    DirectoryAccessPanel(directoryAccess, clientAccess, ComposeModalRequester { }) { selected ->
                        { selected(null) }
                    }
                }
            }
        }

        composeTestRule.onNodeWithText("Unavailable").assertExists()
        composeTestRule.onNodeWithText("Reselect directory").performClick()
        composeTestRule.onNodeWithText("Unavailable").assertExists()
        verify(exactly = 0) { clientAccess.reactivateDirectoryGrant(any(), any(), any()) }
    }

    @Test
    fun `cancelling native directory selection does not prepare or persist a grant`() {
        val directoryAccess = mockk<DirectoryGrantAdministrationPort>(relaxed = true)
        val clientAccess = mockk<ClientDirectoryGrantAdministrationPort>()

        composeTestRule.setContent {
            MaterialTheme {
                DirectoryAccessPanel(directoryAccess, clientAccess, ComposeModalRequester { }) { selected ->
                    { selected(null) }
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("Browse local directories").performClick()
        composeTestRule.onNodeWithContentDescription("Grant directory").assertIsNotEnabled()
        verify(exactly = 0) { clientAccess.prepareDirectoryGrant(any(), any()) }
        verify(exactly = 0) { directoryAccess.addClientGrant(any(), any(), any()) }
    }

    @Test
    fun `native selection grants only through the owning client after explicit confirmation`() {
        val directoryAccess = mockk<DirectoryGrantAdministrationPort>(relaxed = true)
        val clientAccess = mockk<ClientDirectoryGrantAdministrationPort>()
        val path = File("sample-documents").absoluteFile
        val mode = DirectoryAccessMode.READ_WRITE
        val registration = ClientDirectoryCapabilityRegistration("grant", "desktop", "capability")
        val saved = CompletionIdlingResource("client directory granted")
        every { clientAccess.prepareDirectoryGrant(path.absolutePath, mode) } returns registration
        every { directoryAccess.addClientGrant(registration, path.name, mode) } answers {
            saved.complete()
            DirectoryGrantView("grant", path.name, DirectoryGrantOrigin.CLIENT, "Desktop", mode, null, true, null)
        }

        composeTestRule.setContent {
            MaterialTheme {
                DirectoryAccessPanel(directoryAccess, clientAccess, ComposeModalRequester { }) { selected ->
                    { selected(path) }
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("Browse local directories").performClick()
        verify(exactly = 0) { clientAccess.prepareDirectoryGrant(any(), any()) }
        composeTestRule.onNodeWithText("Read and write").performClick()
        composeTestRule.awaitCompletion(saved) {
            composeTestRule.onNodeWithContentDescription("Grant directory").performClick()
        }
        verify(exactly = 1) { clientAccess.prepareDirectoryGrant(path.absolutePath, mode) }
        verify(exactly = 1) { directoryAccess.addClientGrant(registration, path.name, mode) }
    }
}
