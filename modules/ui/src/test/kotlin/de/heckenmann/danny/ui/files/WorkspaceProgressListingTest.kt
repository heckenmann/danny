/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals

/** Count file-list accesses in the full renderer, including sorting and row composition. */
class WorkspaceProgressListingTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `progress alone must not rescan the visible file list after select all`() {
        val reads = AtomicInteger()
        val files =
            object : AbstractList<WorkspaceFile>() {
                override val size = 10_000

                override fun get(index: Int): WorkspaceFile {
                    reads.incrementAndGet()
                    return WorkspaceFile("$index", "file$index.txt", "file$index.txt", "text/plain", 5, null, "", "")
                }
            }
        val port = mockk<WorkspaceFilePort>(relaxed = true)
        val progress = mutableStateOf(1L)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.size(680.dp, 460.dp)) {
                    WorkspaceFileResults(
                        listing = WorkspaceBrowserListing(emptyList(), files),
                        visibleFiles = files,
                        currentDirectory = "",
                        downloads = listOf(WorkspaceDownload("job", "a.bin", WorkspaceDownloadState.DOWNLOADING, progress.value, 100)),
                        crossFolderSearch = false,
                        downloadControls = WorkspaceDownloadControls({ true }, { _, _, _ -> }),
                        sort = WorkspaceBrowserSort(),
                        workspaceFileService = port,
                        modalRequester = ComposeModalRequester {},
                        refresh = {},
                        setStatus = {},
                        onOpenDirectory = {},
                        onOpenCanvas = {},
                        onImportSvg = {},
                        onSaveAs = null,
                    )
                }
            }
        }
        val first = compose.onNodeWithText("file0.txt")
        first.performSemanticsAction(SemanticsActions.RequestFocus)
        first.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.A) } }
        val total = "10000 selected · ${formatWorkspaceFileSize(50_000L)}"
        compose.waitUntil(10_000) { compose.onAllNodesWithText(total).fetchSemanticsNodes().isNotEmpty() }
        val before = reads.get()
        for (next in listOf(5L, 10L, 55L)) {
            compose.runOnIdle { progress.value = next }
            compose.onNodeWithText("$next B / 100 B", substring = true).assertExists()
            first.assertIsSelected()
            compose.onNodeWithText(total).assertExists()
        }
        assertEquals(0, reads.get() - before)
    }
}
