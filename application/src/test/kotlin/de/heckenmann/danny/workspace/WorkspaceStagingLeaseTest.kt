/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Checks that startup recovers abandoned application staging but never a live or unknown directory. */
class WorkspaceStagingLeaseTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `only abandoned recognized partials are recovered`() {
        val abandoned = abandonedDirectory()
        Files.writeString(abandoned.resolve(".danny-transfer-7.part"), "unfinished")
        val unrelated = Files.writeString(root.resolve("personal.part"), "keep")
        val unfamiliar = abandonedDirectory()
        val unfamiliarFile = Files.writeString(unfamiliar.resolve("other.txt"), "keep")
        val unknownPartial = Files.writeString(unfamiliar.resolve(".danny-transfer-8.part"), "keep")
        val unmarked = abandonedDirectory(marker = "")
        val unmarkedPartial = Files.writeString(unmarked.resolve(".danny-transfer-9.part"), "keep")

        WorkspaceStagingLease.recoverAbandoned(root) { error("Unexpected filesystem error") }

        assertFalse(Files.exists(abandoned))
        for (file in listOf(unrelated, unfamiliarFile, unknownPartial, unmarkedPartial)) {
            assertEquals("keep", Files.readString(file))
        }
    }

    @Test
    fun `another active lease keeps its incomplete data until orderly close`() {
        val directory =
            WorkspaceStagingLease.create(root).use { lease ->
                val partial = Files.writeString(lease.directory.resolve(".danny-transfer-1.part"), "active")
                WorkspaceStagingLease.recoverAbandoned(root) { error("Unexpected filesystem error") }
                assertTrue(Files.exists(partial))
                lease.directory
            }
        assertFalse(Files.exists(directory))
    }

    private fun abandonedDirectory(marker: String = "Danny workspace staging v1\n"): Path =
        Files.createTempDirectory(root, ".danny-workspace-staging-v1-").also {
            Files.writeString(it.resolve(".lease"), marker)
        }
}
