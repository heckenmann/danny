/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.agent.AgentManager
import de.heckenmann.danny.agent.ConversationContextPolicy
import de.heckenmann.danny.protocol.DownloadActivity
import de.heckenmann.danny.protocol.DownloadActivityStatus
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test

/** Verifies that download lifecycle transitions reach the main-agent conversation. */
class WorkspaceDownloadNotificationServiceTest {
    @Test
    fun `completed download is appended as a main-agent notification`() {
        val eventBus = WorkspaceDownloadEventBus()
        val manager = mockk<AgentManager>(relaxed = true)
        val notifications = WorkspaceDownloadNotificationService(eventBus, manager)

        eventBus.publish(
            DownloadActivity(
                id = "download-1",
                relativePath = "downloads/report.pdf",
                status = DownloadActivityStatus.COMPLETED,
                downloadedBytes = 42,
                totalBytes = 42,
                mimeType = "application/pdf",
                sizeBytes = 42,
                sha256 = "abc123",
                validationResult = "accepted",
            ),
        )

        verify {
            manager.appendSystemMessage(
                match {
                    it.contains("Workspace download completed: downloads/report.pdf") &&
                        it.contains("available to Danny")
                },
                match {
                    it.orEmpty().contains("workspace_download") &&
                        it.contains("downloadedBytes") &&
                        it.contains("mimeType") &&
                        it.contains("validationResult")
                },
                ConversationContextPolicy.SUMMARY_SOURCE,
            )
        }
        notifications.destroy()
    }

    @Test
    fun `download progress is retained for audit but excluded from provider context`() {
        val eventBus = WorkspaceDownloadEventBus()
        val manager = mockk<AgentManager>(relaxed = true)
        val notifications = WorkspaceDownloadNotificationService(eventBus, manager)

        eventBus.publish(
            DownloadActivity(
                id = "download-1",
                relativePath = "downloads/report.pdf",
                status = DownloadActivityStatus.STARTED,
                downloadedBytes = 0,
            ),
        )

        verify {
            manager.appendSystemMessage(
                match { it.contains("Workspace download started") },
                any(),
                ConversationContextPolicy.AUDIT_ONLY,
            )
        }
        notifications.destroy()
    }
}
