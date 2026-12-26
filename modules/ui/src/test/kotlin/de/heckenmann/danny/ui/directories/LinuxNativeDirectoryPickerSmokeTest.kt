/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.directories

import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.FileKitDialogSettings
import io.github.vinceglb.filekit.dialogs.openDirectoryPicker
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exercises the actual GTK portal dialogs in a dedicated, opted-in Linux CI session. */
class LinuxNativeDirectoryPickerSmokeTest {
    @Test(timeout = 90_000)
    fun `native folder chooser cancels then returns the selected child`() {
        assumeTrue(System.getenv("DANNY_NATIVE_LINUX_FOLDER_SMOKE") == "true")
        check(System.getenv("GITHUB_ACTIONS") == "true")
        check(System.getProperty("os.name").startsWith("Linux"))
        val fixture = Path.of(checkNotNull(System.getenv("DANNY_NATIVE_FOLDER_FIXTURE")))
        val title = checkNotNull(System.getenv("DANNY_NATIVE_FOLDER_TITLE"))
        val selected = fixture.resolve("selected")
        check(Files.isDirectory(selected))
        check(title.matches(Regex("Danny folder smoke [a-f0-9]{32}")))

        runBlocking {
            val location = PlatformFile(fixture.toFile())
            // The Linux driver targets the GTK portal process, never an in-process Swing window.
            assertNull(FileKit.openDirectoryPicker(location, FileKitDialogSettings(title = "$title cancel")))
            val chosen = assertNotNull(FileKit.openDirectoryPicker(location, FileKitDialogSettings(title = "$title select")))
            assertTrue(Files.isSameFile(selected, chosen.file.toPath()), "The picker did not return the selected child folder")
        }
    }
}
