/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val MAC_FIXTURE = "DANNY_MAC_OPEN_SMOKE_ROOT"
private const val WINDOWS_FIXTURE = "DANNY_WINDOWS_OPEN_SMOKE_FILE"
private const val LINUX_FIXTURE = "DANNY_LINUX_OPEN_SMOKE_FILE"
private const val NATIVE_SMOKE_WAIT_SECONDS = 15L

/** Exercises the public native association boundary with test bundles, not any user document. */
class MacWorkspaceNativeOpenSmokeTest {
    @Test
    fun `chosen app receives only the synthetic file`() {
        val fixture = System.getenv(MAC_FIXTURE)
        assumeTrue(System.getProperty("os.name").startsWith("Mac") && !fixture.isNullOrBlank())
        val root = Path.of(requireNotNull(fixture)).toRealPath()
        val document = root.resolve("Synthetic document with spaces.txt")
        val firstBundle = root.resolve("DannySmokeFirst.app")
        val secondBundle = root.resolve("DannySmokeSecond.app")
        val firstMarker = root.resolve("DannySmokeFirst.opened")
        val secondMarker = root.resolve("DannySmokeSecond.opened")
        val applications = MacWorkspaceApplications()

        // Enumeration is the native operation also used before the user cancels the Compose chooser.
        val associations = applications.forFile(document)
        assertTrue(associations.any { isFixtureBundle(it.id, firstBundle) }, "Native adapter omitted the first registered fixture app")
        val selected = associations.single { isFixtureBundle(it.id, secondBundle) }
        assertFalse(Files.exists(firstMarker) || Files.exists(secondMarker))

        assertTrue(applications.launch(document, selected))
        assertReceivedDocument(document, secondMarker)
        assertFalse(Files.exists(firstMarker), "The unselected application also opened")

        assertTrue(applications.launchSelectedBundle(document, firstBundle))
        assertReceivedDocument(document, firstMarker)
    }

    private fun isFixtureBundle(
        candidate: String,
        expected: Path,
    ): Boolean = runCatching { Files.isSameFile(Path.of(candidate), expected) }.getOrDefault(false)
}

/** Exercises GIO file association discovery and launch in isolated XDG directories. */
class LinuxWorkspaceNativeOpenSmokeTest {
    @Test
    fun `chosen GIO association receives only the synthetic file`() {
        val fixture = System.getenv(LINUX_FIXTURE)
        assumeTrue(System.getProperty("os.name") == "Linux" && !fixture.isNullOrBlank())
        val file = Path.of(requireNotNull(fixture)).toRealPath()
        val firstMarker = file.resolveSibling("First.opened")
        val secondMarker = file.resolveSibling("Second.opened")
        val applications = LinuxWorkspaceApplications()
        val associations = applications.forFile(file)
        assertTrue(associations.any { it.id == "danny-smoke-First.desktop" })
        val selected = associations.single { it.id == "danny-smoke-Second.desktop" }
        assertFalse(Files.exists(firstMarker) || Files.exists(secondMarker))

        assertTrue(applications.launch(file, selected))
        assertReceivedDocument(file, secondMarker)
        assertFalse(Files.exists(firstMarker), "The unselected GIO application also opened")

        assertTrue(launchWorkspaceCopyWithExecutable(file, file.resolveSibling("receive-manual")))
        assertReceivedDocument(file, file.resolveSibling("Manual.opened"))
    }
}

/** Exercises Windows Shell discovery and one-file invocation using registered synthetic applications. */
class WindowsWorkspaceNativeOpenSmokeTest {
    @Test
    fun `chosen Windows association receives only the synthetic file`() {
        val fixture = System.getenv(WINDOWS_FIXTURE)
        assumeTrue(System.getProperty("os.name").startsWith("Windows") && !fixture.isNullOrBlank())
        val file = Path.of(requireNotNull(fixture)).toRealPath()
        require(file.fileName.toString().endsWith(".danny-opensmoke"))
        val bin = file.parent.resolve("bin")
        val firstMarker = file.resolveSibling("DannySmokeFirst.opened")
        val secondMarker = file.resolveSibling("DannySmokeSecond.opened")
        val applications = WindowsWorkspaceApplications()
        val associations = applications.forFile(file)
        assertTrue(associations.any { it.id.equals(bin.resolve("DannySmokeFirst.exe").toString(), ignoreCase = true) })
        val selected = associations.single { it.id.equals(bin.resolve("DannySmokeSecond.exe").toString(), ignoreCase = true) }
        assertFalse(applications.launch(file, selected.copy(id = "unregistered")))
        assertFalse(Files.exists(firstMarker) || Files.exists(secondMarker))

        assertTrue(applications.launch(file, selected))
        assertReceivedDocument(file, secondMarker)
        assertFalse(Files.exists(firstMarker), "The unselected Windows application also opened")

        assertTrue(launchWorkspaceCopyWithExecutable(file, bin.resolve("DannySmokeFirst.exe"), "exe"))
        assertReceivedDocument(file, firstMarker)
    }
}

private fun assertReceivedDocument(
    file: Path,
    marker: Path,
) {
    val deadline = System.nanoTime() + Duration.ofSeconds(NATIVE_SMOKE_WAIT_SECONDS).toNanos()
    while (!Files.exists(marker) && System.nanoTime() < deadline) Thread.sleep(100)
    assertTrue(Files.exists(marker), "Selected fixture application did not receive an open event")
    assertTrue(Files.isSameFile(file, Path.of(Files.readString(marker))))
}
