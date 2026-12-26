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

/** Exercises FileKit's actual Windows dialog, opt-in on a disposable interactive CI runner. */
class WindowsNativeDirectoryPickerSmokeTest {
    @Test
    fun `native folder chooser returns cancellation then the exact directory`() {
        assumeTrue(System.getenv("DANNY_NATIVE_FOLDER_SMOKE") == "true")
        check(System.getenv("GITHUB_ACTIONS") == "true")
        check(System.getProperty("os.name").startsWith("Windows"))
        val fixture = Path.of(checkNotNull(System.getenv("DANNY_NATIVE_FOLDER_FIXTURE")))
        val title = checkNotNull(System.getenv("DANNY_NATIVE_FOLDER_TITLE"))
        check(Files.isDirectory(fixture))
        check(title.matches(Regex("Danny folder smoke [a-f0-9]{32}")))

        runBlocking {
            val location = PlatformFile(fixture.toFile())
            // The driver cancels the uniquely titled first dialog and selects the fixture in the second.
            val cancelled = FileKit.openDirectoryPicker(location, FileKitDialogSettings(title = "$title cancel"))
            assertNull(cancelled)
            val chosen = FileKit.openDirectoryPicker(location, FileKitDialogSettings(title = "$title select"))
            assertNotNull(chosen)
            assertTrue(Files.isSameFile(fixture, chosen.file.toPath()))
        }
    }
}
