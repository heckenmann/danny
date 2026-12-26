/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import de.heckenmann.danny.ui.files.LocalWorkspaceExternalApplication
import de.heckenmann.danny.ui.files.WorkspaceApplicationChoice
import de.heckenmann.danny.ui.files.WorkspaceExternalApplication
import de.heckenmann.danny.ui.files.WorkspaceExternalOpenResult
import de.heckenmann.danny.ui.files.chooseWorkspaceApplication
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

/** Installs a desktop-only Open With launcher in the workspace. */
@Composable
internal fun DesktopWorkspaceApplicationChooser(content: @Composable () -> Unit) {
    val launcher = remember { platformWorkspaceApplication() }
    CompositionLocalProvider(LocalWorkspaceExternalApplication provides launcher, content = content)
}

private fun platformWorkspaceApplication(): WorkspaceExternalApplication? {
    val os = System.getProperty("os.name").lowercase(Locale.ROOT)
    return when {
        os.startsWith("windows") ->
            WorkspaceAssociationLauncher(
                WindowsWorkspaceApplications(),
                setOf("exe"),
                { workspaceExecutable(it, "exe") != null },
            ) { file, application -> launchWorkspaceCopyWithExecutable(file, application, "exe") }
        os == "linux" ->
            WorkspaceAssociationLauncher(
                LinuxWorkspaceApplications(),
                null,
                { workspaceExecutable(it) != null },
                ::launchWorkspaceCopyWithExecutable,
            )
        os.startsWith("mac") ->
            MacWorkspaceApplications().let { applications ->
                WorkspaceAssociationLauncher(
                    applications,
                    setOf("app"),
                    { workspaceApplicationBundle(it) != null },
                    applications::launchSelectedBundle,
                )
            }
        else -> null
    }
}

private class WorkspaceAssociationLauncher(
    private val applications: DesktopWorkspaceAssociations,
    private val extensions: Set<String>?,
    private val isApplication: (Path) -> Boolean,
    private val openSelectedPath: (Path, Path) -> Boolean,
) : WorkspaceExternalApplication {
    override suspend fun chooseAndOpen(
        file: Path,
        modalRequester: ComposeModalRequester,
    ): WorkspaceExternalOpenResult {
        val options =
            applications.forFile(file).sortedWith(
                compareBy<DesktopWorkspaceAssociation> { it.name.lowercase(Locale.ROOT) }.thenBy { it.id },
            )
        val choice =
            modalRequester.chooseWorkspaceApplication(
                file.fileName.toString(),
                options.map { WorkspaceApplicationChoice.Associated(it.id, it.name) },
                extensions,
                isApplication,
            ) ?: return WorkspaceExternalOpenResult.CANCELLED
        currentCoroutineContext().ensureActive()
        val launched =
            when (choice) {
                is WorkspaceApplicationChoice.Associated ->
                    options.firstOrNull { it.id == choice.id && it.name == choice.name }?.let { applications.launch(file, it) } ?: false
                is WorkspaceApplicationChoice.Local -> openSelectedPath(file, choice.path)
            }
        check(launched) { "Could not open the file with the selected application." }
        return WorkspaceExternalOpenResult.OPENED
    }
}

/** Starts a user-selected executable with one document argument and without a shell command string. */
internal fun launchWorkspaceCopyWithExecutable(
    file: Path,
    picked: Path,
    requiredExtension: String? = null,
): Boolean {
    if (!file.isAbsolute || !Files.isRegularFile(file)) return false
    val executable = workspaceExecutable(picked, requiredExtension) ?: return false
    val process =
        ProcessBuilder(executable.toString(), file.toString())
            .directory(file.parent.toFile())
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
    try {
        process.outputStream.close()
    } catch (_: IOException) {
        // The application has already started and owns the document.
    }
    return true
}

private fun workspaceExecutable(
    picked: Path,
    requiredExtension: String? = null,
): Path? {
    if (!picked.isAbsolute) return null
    val executable = runCatching { picked.toRealPath() }.getOrNull() ?: return null
    if (!Files.isRegularFile(executable) || !Files.isExecutable(executable)) return null
    if (requiredExtension != null && !executable.fileName.toString().endsWith(".$requiredExtension", ignoreCase = true)) return null
    return executable
}
