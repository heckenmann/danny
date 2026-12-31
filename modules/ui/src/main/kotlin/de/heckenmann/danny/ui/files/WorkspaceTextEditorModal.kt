/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceEditorSaveResult
import de.heckenmann.danny.protocol.WorkspaceEditorText
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceTextEditorFormat
import de.heckenmann.danny.ui.components.ButtonLabel
import de.heckenmann.danny.ui.components.ComposeMarkdown
import de.heckenmann.danny.ui.components.toUiErrorMessage
import de.heckenmann.danny.ui.modal.ComposeContentModal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Opens one workspace text record without exposing its host path or silently discarding an edit. */
internal fun workspaceTextEditorModal(
    file: WorkspaceFile,
    files: WorkspaceFilePort,
    onSaved: (WorkspaceFile) -> Unit,
): ComposeContentModal {
    val session = WorkspaceTextEditorSession()
    return ComposeContentModal(
        title = "Workspace text editor",
        canDismiss = { !session.dirty && !session.busy },
    ) { dismiss ->
        WorkspaceTextEditor(file, files, session, onSaved, dismiss)
    }
}

private class WorkspaceTextEditorSession {
    var snapshot by mutableStateOf<WorkspaceEditorText?>(null)
    val draftField = TextFieldState()
    val draft: String get() = draftField.text.toString()
    var editing by mutableStateOf(false)
    var busy by mutableStateOf(true)
    var discard by mutableStateOf(false)
    var conflict by mutableStateOf<WorkspaceEditorText?>(null)
    var error by mutableStateOf<String?>(null)
    val dirty: Boolean get() = snapshot?.text?.let { it != draft } == true

    fun load(value: WorkspaceEditorText) {
        snapshot = value
        draftField.edit {
            replace(0, length, value.text)
            selection = TextRange(length)
        }
        conflict = null
        editing = false
    }

    fun requestClose(dismiss: () -> Unit) {
        if (busy) return
        if (dirty) discard = true else dismiss()
    }

    fun beginSave(): Boolean {
        if (busy || !dirty || !editing) return false
        conflict = null
        busy = true
        return true
    }

    suspend fun save(
        files: WorkspaceFilePort,
        fileId: String,
        revision: String,
        onSaved: (WorkspaceFile) -> Unit,
    ) = operation {
        val content = draft
        when (val result = withContext(Dispatchers.IO) { files.saveEditorText(fileId, content, revision) }) {
            is WorkspaceEditorSaveResult.Saved -> {
                snapshot = snapshot?.copy(text = content, revision = result.file.sha256)
                editing = false
                onSaved(result.file)
            }
            WorkspaceEditorSaveResult.Conflict -> {
                conflict = withContext(Dispatchers.IO) { files.readEditorText(fileId) }
            }
        }
    }

    suspend fun operation(block: suspend () -> Unit) {
        busy = true
        error = null
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.toUiErrorMessage()
        } finally {
            busy = false
        }
    }
}

@Composable
private fun WorkspaceTextEditor(
    file: WorkspaceFile,
    files: WorkspaceFilePort,
    session: WorkspaceTextEditorSession,
    onSaved: (WorkspaceFile) -> Unit,
    dismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var loadAttempt by remember { mutableStateOf(0) }
    LaunchedEffect(file.id, loadAttempt) {
        session.operation { session.load(withContext(Dispatchers.IO) { files.readEditorText(file.id) }) }
    }

    val close = { session.requestClose(dismiss) }
    val save: (String) -> Unit = { revision ->
        if (session.beginSave()) scope.launch { session.save(files, file.id, revision, onSaved) }
    }
    val snapshot = session.snapshot
    Column(
        modifier = Modifier.widthIn(max = 900.dp).fillMaxWidth().workspaceEditorKeys(session, close, save),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(file.relativePath, style = MaterialTheme.typography.titleSmall)
        session.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (snapshot == null) {
            Text(if (session.busy) "Loading file…" else "The file could not be opened.")
            Row {
                TextButton(onClick = { loadAttempt++ }, enabled = !session.busy) { ButtonLabel(Icons.Filled.Refresh, "Retry") }
                TextButton(onClick = close, enabled = !session.busy) { ButtonLabel(Icons.Filled.Close, "Close") }
            }
        } else {
            EditorDocumentBody(snapshot, session)
            EditorActions(snapshot, session, save, close, dismiss)
        }
    }
}

private fun Modifier.workspaceEditorKeys(
    session: WorkspaceTextEditorSession,
    close: () -> Unit,
    save: (String) -> Unit,
): Modifier =
    onPreviewKeyEvent { key ->
        if (key.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when {
            key.key == Key.Escape && session.dirty -> true.also { close() }
            key.key == Key.S && (key.isCtrlPressed || key.isMetaPressed) ->
                true.also {
                    if (session.conflict == null && !session.discard) session.snapshot?.revision?.let(save)
                }
            else -> false
        }
    }

@Composable
private fun EditorDocumentBody(
    snapshot: WorkspaceEditorText,
    session: WorkspaceTextEditorSession,
) {
    if (snapshot.revision == null) Text("This file is large. Showing a read-only preview.")
    val accent = MaterialTheme.colorScheme.primary
    val highlighted =
        remember(snapshot.format, accent) {
            OutputTransformation {
                highlightWorkspaceEditorText(asCharSequence().toString(), snapshot.format, accent)
                    .spanStyles
                    .forEach { span -> addStyle(span.item, span.start, span.end) }
            }
        }
    if (session.editing) {
        OutlinedTextField(
            state = session.draftField,
            enabled = !session.busy && !session.discard && session.conflict == null,
            modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 480.dp),
            label = { Text("File contents") },
            outputTransformation = highlighted,
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        )
    } else {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 200.dp, max = 480.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            SelectionContainer {
                if (snapshot.format == WorkspaceTextEditorFormat.MARKDOWN) {
                    ComposeMarkdown(session.draft, conversationPort = null, clientImagePort = null)
                } else {
                    val display =
                        remember(session.draft, snapshot.format, accent) {
                            highlightWorkspaceEditorText(session.draft, snapshot.format, accent)
                        }
                    Text(display, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
private fun EditorActions(
    snapshot: WorkspaceEditorText,
    session: WorkspaceTextEditorSession,
    save: (String) -> Unit,
    close: () -> Unit,
    dismiss: () -> Unit,
) {
    val conflict = session.conflict
    when {
        session.discard -> {
            Text("Discard your unsaved changes?")
            Row {
                TextButton(onClick = { session.discard = false }) { ButtonLabel(Icons.Filled.Edit, "Keep editing") }
                TextButton(onClick = {
                    session.load(snapshot)
                    dismiss()
                }) { ButtonLabel(Icons.Filled.DeleteOutline, "Discard changes") }
            }
        }
        conflict != null -> {
            Text("The file changed on disk. Your draft is still here.", color = MaterialTheme.colorScheme.error)
            Row {
                TextButton(onClick = close) { ButtonLabel(Icons.Filled.Close, "Cancel") }
                TextButton(
                    onClick = { session.load(conflict) },
                ) { ButtonLabel(Icons.Filled.Restore, "Discard draft and load disk version") }
                TextButton(onClick = { conflict.revision?.let(save) }, enabled = conflict.revision != null) {
                    ButtonLabel(Icons.Filled.Save, "Overwrite disk version")
                }
            }
        }
        else -> {
            if (session.dirty) Text("Modified", style = MaterialTheme.typography.labelSmall)
            Row {
                TextButton(
                    onClick = close,
                    enabled = !session.busy,
                ) { ButtonLabel(Icons.Filled.Close, if (session.editing) "Cancel" else "Close") }
                TextButton(
                    onClick = { session.editing = true },
                    enabled = !session.editing && !session.busy && snapshot.revision != null,
                ) { ButtonLabel(Icons.Filled.Edit, "Edit") }
                TextButton(
                    onClick = { snapshot.revision?.let(save) },
                    enabled = session.editing && session.dirty && !session.busy,
                ) { ButtonLabel(Icons.Filled.Save, "Save") }
            }
        }
    }
}
