/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.directories

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.FileKitDialogSettings
import io.github.vinceglb.filekit.dialogs.openDirectoryPicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exercises the actual macOS folder picker on an opted-in, disposable GitHub runner. */
class MacNativeDirectoryPickerSmokeTest {
    @Test(timeout = 60_000)
    fun `native folder chooser cancels then returns the exact directory`() {
        assumeTrue(System.getenv("DANNY_NATIVE_MAC_FOLDER_SMOKE") == "true")
        check(System.getenv("GITHUB_ACTIONS") == "true")
        check(System.getProperty("os.name").startsWith("Mac"))
        val fixture = Path.of(checkNotNull(System.getenv("DANNY_NATIVE_FOLDER_FIXTURE")))
        val title = checkNotNull(System.getenv("DANNY_NATIVE_FOLDER_TITLE"))
        val expected = fixture.resolve("danny-native-selected")
        check(Files.isDirectory(expected))
        check(title.matches(Regex("Danny folder smoke [a-f0-9]{32}")))
        val outcome = CompletableFuture<Result<Unit>>()
        application(exitProcessOnExit = false) {
            Window(onCloseRequest = ::exitApplication, title = "Danny folder smoke host") {
                LaunchedEffect(Unit) {
                    try {
                        outcome.complete(
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    // Each modal must be observed before its platform result is accepted.
                                    assertNull(open(fixture, "$title cancel", accept = false), "Cancellation returned a directory")
                                    val selection = open(fixture, "$title select", accept = true)
                                    val chosen = assertNotNull(selection, "Selection returned no directory")
                                    val returned = chosen.file.toPath()
                                    val kind = if (Files.isSameFile(fixture, returned)) "fixture parent" else "unexpected directory"
                                    assertTrue(Files.isSameFile(expected, returned), "Selection returned a different directory: $kind")
                                }
                            },
                        )
                    } finally {
                        exitApplication()
                    }
                }
            }
        }
        outcome.get(1, TimeUnit.SECONDS).getOrThrow()
    }

    private fun open(
        path: Path,
        message: String,
        accept: Boolean,
    ): PlatformFile? {
        val phase = if (accept) "select" else "cancel"
        val evidence = AtomicReference("no matching fixture panel")
        val observed = AtomicBoolean()
        val finished = AtomicBoolean()
        val timedOut = AtomicBoolean()
        val driver =
            Thread {
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
                if (accept && selectAccessibleFixture(message, finished, deadline, evidence)) observed.set(true)
                var nextInputAt = 0L
                var stage = 0
                while (!finished.get() && System.nanoTime() < deadline) {
                    if (!observed.get() && System.nanoTime() >= nextInputAt) {
                        MacNativeOpenPanelDriver.attempt(
                            path,
                            message,
                            accept,
                            stage,
                            {
                                if (accept && stage < 3) {
                                    // The remote sheet must process each input before the next one.
                                    stage++
                                    nextInputAt = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(850)
                                    true
                                } else {
                                    observed.compareAndSet(false, true)
                                }
                            },
                            evidence::set,
                        )
                    }
                    Thread.sleep(250)
                }
                if (!finished.get()) {
                    // Dismiss only the identified fixture panel, and never accept this run as a pass.
                    timedOut.set(true)
                    MacNativeOpenPanelDriver.attempt(path, message, false, 0, { true }, { })
                }
            }.apply {
                name = "native-folder-smoke-driver"
                isDaemon = true
                start()
            }
        val result =
            try {
                runBlocking {
                    FileKit.openDirectoryPicker(PlatformFile(path.toFile()), FileKitDialogSettings(title = message))
                }
            } finally {
                finished.set(true)
                driver.join(TimeUnit.SECONDS.toMillis(22))
            }
        assertTrue(observed.get(), "AppKit $phase did not dispatch on the fixture panel: ${evidence.get()}")
        assertTrue(!timedOut.get(), "AppKit $phase did not finish after dispatch: ${evidence.get()}")
        return result
    }

    /** Drives only the tagged fixture dialog using the runner's existing accessibility permission. */
    private fun selectAccessibleFixture(
        message: String,
        finished: AtomicBoolean,
        deadline: Long,
        evidence: AtomicReference<String>,
    ): Boolean {
        var accessibilityDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4)
        while (!finished.get() && System.nanoTime() < accessibilityDeadline) {
            when (checkNotNull(MacNativeOpenPanelDriver.selectAccessibleFixture(message))) {
                MacNativeOpenPanelDriver.AccessibleSelection.CONFIRMED -> return true
                MacNativeOpenPanelDriver.AccessibleSelection.SELECTED -> accessibilityDeadline = deadline
                MacNativeOpenPanelDriver.AccessibleSelection.UNAVAILABLE -> return false
                MacNativeOpenPanelDriver.AccessibleSelection.WAITING -> Unit
            }
            evidence.set("accessibility fixture selection")
            Thread.sleep(250)
        }
        return false
    }
}
