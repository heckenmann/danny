/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceMutation
import de.heckenmann.danny.protocol.WorkspaceMutationOutcome
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import de.heckenmann.danny.ui.modal.ComposeConfirmationModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

private const val MUTATIONS_PER_REQUEST = 100

/** Keeps the internal file clipboard separate from system text and outside the folder-specific selection state. */
internal class WorkspaceBatchActions {
    private var clipboard by mutableStateOf(WorkspaceBatchClipboard())
    private var busy by mutableStateOf(false)

    /** Captures only explicitly selected, actionable files and directories. */
    fun capture(
        sources: List<WorkspaceMutationSource>,
        move: Boolean,
        setStatus: (String) -> Unit,
    ): Boolean {
        if (sources.isEmpty() || busy) return false
        clipboard = WorkspaceBatchClipboard(sources, move)
        val verb = if (move) "Ready to move" else "Ready to copy"
        setStatus("$verb ${sources.size} item(s). Open a destination folder and paste.")
        return true
    }

    /** Preserves any unsuccessful cut item; copying remains repeatable. */
    fun paste(
        destination: String,
        execute: (List<WorkspaceMutation>, (Int, WorkspaceMutationOutcome) -> Unit) -> Boolean,
    ): Boolean {
        if (clipboard.sources.isEmpty()) return false
        val snapshot = clipboard
        return execute(snapshot.transfers(destination)) { index, outcome ->
            if (snapshot.move && outcome is WorkspaceMutationOutcome.Applied) {
                clipboard = clipboard.copy(sources = clipboard.sources - snapshot.sources[index])
            }
        }
    }

    /** Serializes batch changes and preserves the cancellation signal from the owning panel. */
    internal suspend fun run(
        files: WorkspaceFilePort,
        mutations: List<WorkspaceMutation>,
        onOutcome: (Int, WorkspaceMutationOutcome) -> Unit,
        refresh: () -> Unit,
        setStatus: (String) -> Unit,
        resolve: suspend (WorkspaceMutation.Transfer, WorkspaceMutationOutcome.Conflict) -> WorkspaceConflictDecision,
    ) {
        if (busy) return
        busy = true
        var processed = 0
        var applied = 0
        var conflicts = 0
        var cancelledRemaining = false
        try {
            for (chunk in mutations.chunked(MUTATIONS_PER_REQUEST)) {
                val outcomes = runInterruptible(Dispatchers.IO) { files.applyMutations(chunk) }
                check(outcomes.size == chunk.size)
                val (ordinary, collisions) =
                    outcomes.withIndex().partition { (_, outcome) ->
                        outcome !is WorkspaceMutationOutcome.Conflict
                    }
                for ((index, outcome) in ordinary) {
                    applied += outcome.appliedCount()
                    onOutcome(processed + index, outcome)
                }
                for ((index, conflict) in collisions) {
                    val outcome = resolveBatchConflict(files, chunk[index], conflict, cancelledRemaining, resolve)
                    if (outcome == null) cancelledRemaining = true
                    applied += outcome.appliedCount()
                    conflicts += outcome.conflictCount()
                    if (outcome != null) onOutcome(processed + index, outcome)
                }
                processed += chunk.size
                if (cancelledRemaining) break
            }
            val failures = processed - applied - conflicts
            val summary = "Completed $applied of ${mutations.size}. Conflicts: $conflicts. Other failures: $failures."
            setStatus(if (cancelledRemaining) "Remaining changes cancelled. $summary" else summary)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            setStatus("Workspace action stopped after $applied confirmed change(s). Check the refreshed list before retrying.")
        } finally {
            busy = false
            refresh()
        }
    }

    /** Keeps paste visible even when the destination list has no focusable rows. */
    fun canPaste(): Boolean = clipboard.sources.isNotEmpty() && !busy

    /** Blocks additional commands while a batch is running. */
    fun acceptsCommands(): Boolean = !busy
}

private fun WorkspaceMutationOutcome?.appliedCount(): Int = if (this is WorkspaceMutationOutcome.Applied) 1 else 0

private fun WorkspaceMutationOutcome?.conflictCount(): Int = if (this == null || this is WorkspaceMutationOutcome.Conflict) 1 else 0

private suspend fun resolveBatchConflict(
    files: WorkspaceFilePort,
    mutation: WorkspaceMutation,
    outcome: WorkspaceMutationOutcome,
    cancelled: Boolean,
    resolve: suspend (WorkspaceMutation.Transfer, WorkspaceMutationOutcome.Conflict) -> WorkspaceConflictDecision,
): WorkspaceMutationOutcome? {
    if (cancelled || mutation !is WorkspaceMutation.Transfer || outcome !is WorkspaceMutationOutcome.Conflict) return outcome
    return retryWorkspaceConflict(files, mutation, outcome, resolve)
}

private suspend fun retryWorkspaceConflict(
    files: WorkspaceFilePort,
    transfer: WorkspaceMutation.Transfer,
    conflict: WorkspaceMutationOutcome.Conflict,
    resolve: suspend (WorkspaceMutation.Transfer, WorkspaceMutationOutcome.Conflict) -> WorkspaceConflictDecision,
): WorkspaceMutationOutcome? {
    var current = conflict
    var attemptedTransfer = transfer
    while (true) {
        when (val choice = resolve(transfer, current)) {
            WorkspaceConflictDecision.Skip -> return current
            WorkspaceConflictDecision.CancelRemaining -> return null
            is WorkspaceConflictDecision.KeepBoth, WorkspaceConflictDecision.Replace -> {
                val retry =
                    when (choice) {
                        is WorkspaceConflictDecision.KeepBoth -> transfer.copy(requestedName = choice.name)
                        else ->
                            when {
                                current.replacement != null -> attemptedTransfer.copy(expectedDestination = current.replacement)
                                current.directoryReplacement != null ->
                                    attemptedTransfer.copy(expectedDirectoryDestination = current.directoryReplacement)
                                else -> return current
                            }
                    }
                val outcome = runInterruptible(Dispatchers.IO) { files.applyMutations(listOf(retry)).single() }
                if (outcome !is WorkspaceMutationOutcome.Conflict) return outcome
                current = outcome
                attemptedTransfer = retry
            }
        }
    }
}

/** Ordered typed references survive navigation without treating a displayed name as a file ID. */
internal data class WorkspaceBatchClipboard(
    /** Captured items in visual order. */
    val sources: List<WorkspaceMutationSource> = emptyList(),
    /** Whether paste moves the captured entries rather than copying them. */
    val move: Boolean = false,
) {
    /** Builds transfers to the current authorized workspace folder. */
    fun transfers(destination: String): List<WorkspaceMutation.Transfer> = sources.map { WorkspaceMutation.Transfer(it, destination, move) }
}

/** Connects list commands to the workspace port and the panel's confirmation and status UI. */
@Composable
internal fun rememberWorkspaceBatchCommands(
    files: WorkspaceFilePort,
    modalRequester: ComposeModalRequester,
    refresh: () -> Unit,
    setStatus: (String) -> Unit,
): WorkspaceBatchCommands {
    val state = remember(files) { WorkspaceBatchActions() }
    val scope = rememberCoroutineScope()

    fun execute(
        mutations: List<WorkspaceMutation>,
        onOutcome: (Int, WorkspaceMutationOutcome) -> Unit,
    ): Boolean {
        if (!state.acceptsCommands()) return false
        scope.launch {
            state.run(files, mutations, onOutcome, refresh, setStatus) { transfer, conflict ->
                requestWorkspaceTransferConflict(modalRequester, transfer, conflict)
            }
        }
        return true
    }
    return WorkspaceBatchCommands(
        canPaste = state.canPaste(),
        enabled = state.acceptsCommands(),
        capture = { sources, move -> state.capture(sources, move, setStatus) },
        paste = { destination -> state.paste(destination, ::execute) },
        move = { sources, destination ->
            execute(sources.map { WorkspaceMutation.Transfer(it, destination, move = true) }) { _, _ -> }
        },
        duplicate = { source, path ->
            execute(listOf(workspaceDuplicateMutation(source, path))) { _, _ -> }
        },
        renameDirectory = { directory ->
            if (!state.acceptsCommands()) {
                false
            } else {
                modalRequester.request(
                    workspaceRenameModal(
                        "Rename folder",
                        directory.relativePath.substringAfterLast('/'),
                        isDirectory = true,
                    ) { name, dismiss ->
                        if (execute(listOf(WorkspaceMutation.Rename(directory, name))) { _, _ -> }) dismiss()
                    },
                )
                true
            }
        },
        delete = { sources ->
            if (sources.isEmpty() || !state.acceptsCommands()) {
                false
            } else {
                val includesFolders = sources.any { it is WorkspaceMutationSource.Directory }
                val detail = if (includesFolders) " This includes everything inside the selected folders." else ""
                modalRequester.request(
                    ComposeConfirmationModal(
                        title = "Delete selected items?",
                        message = "Delete ${sources.size} selected workspace item(s)?$detail",
                        confirmDescription = "Delete selected items",
                        onConfirm = {
                            execute(sources.map { WorkspaceMutation.Delete(it, recursive = includesFolders) }) { _, _ -> }
                        },
                    ),
                )
                true
            }
        },
    )
}

private fun workspaceDuplicateMutation(
    source: WorkspaceMutationSource,
    path: String,
): WorkspaceMutation.Transfer {
    val name = path.substringAfterLast('/')
    val extension = if (source is WorkspaceMutationSource.File && '.' in name && !name.startsWith('.')) name.substringAfterLast('.') else ""
    val stem = if (extension.isEmpty()) name else name.substringBeforeLast('.')
    val copyName = "$stem copy" + if (extension.isEmpty()) "" else ".$extension"
    return WorkspaceMutation.Transfer(source, path.substringBeforeLast('/', ""), false, copyName)
}

/** List-level file actions shared by keyboard and other panel controls. */
internal data class WorkspaceBatchCommands(
    /** Indicates that the current folder can receive pending clipboard items. */
    val canPaste: Boolean,
    /** Prevents commands while the previous batch is still running. */
    val enabled: Boolean,
    /** Captures the selected items for a later paste. */
    val capture: (List<WorkspaceMutationSource>, Boolean) -> Boolean,
    /** Applies pending transfers to the specified folder. */
    val paste: (String) -> Boolean,
    /** Moves an explicit drag payload without changing the existing clipboard. */
    val move: (List<WorkspaceMutationSource>, String) -> Boolean,
    /** Copies an item beside its original with a distinct suggested name. */
    val duplicate: (WorkspaceMutationSource, String) -> Boolean,
    /** Requests a new name for a selected folder. */
    val renameDirectory: (WorkspaceMutationSource.Directory) -> Boolean,
    /** Requests explicit confirmation before deletion. */
    val delete: (List<WorkspaceMutationSource>) -> Boolean,
)

/** Publishes a move from a completed drag or reports an already running operation. */
internal fun WorkspaceBatchCommands.moveFromDrag(
    sources: List<WorkspaceMutationSource>,
    destination: String,
    setStatus: (String) -> Unit,
) {
    if (!move(sources, destination)) setStatus("Finish the current workspace operation before moving files.")
}
