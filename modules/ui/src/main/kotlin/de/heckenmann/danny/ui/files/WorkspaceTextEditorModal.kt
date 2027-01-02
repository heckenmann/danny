/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import de.heckenmann.danny.ui.modal.modalPrimaryButton
import de.heckenmann.danny.ui.modal.modalSaveButton
import de.heckenmann.danny.ui.modal.modalSecondaryButton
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
        canDismiss = { !session.busy },
        confirmDismiss = { session.confirmExit(EditorExit.CLOSE) },
    ) { dismiss ->
        WorkspaceTextEditor(file, files, session, onSaved, dismiss)
    }
}

private enum class EditorExit { CANCEL, CLOSE }

private class WorkspaceTextEditorSession {
    var snapshot by mutableStateOf<WorkspaceEditorText?>(null)
    val draftField = TextFieldState()
    val draft: String get() = draftField.text.toString()
    var editing by mutableStateOf(false)
    var busy by mutableStateOf(true)
    var discard by mutableStateOf<EditorExit?>(null)
    var conflict by mutableStateOf<WorkspaceEditorText?>(null)
    var error by mutableStateOf<String?>(null)
    val dirty: Boolean get() = snapshot?.text?.let { it != draft } == true

    fun load(value: WorkspaceEditorText) {
        snapshot = value
        draftField.edit {
            replace(0, length, value.text)
            selection = TextRange(length)
        }
        error = null
        conflict = null
        editing = false
    }

    fun confirmExit(exit: EditorExit): Boolean {
        if (busy) return false
        if (!dirty) return true
        if (discard == null) discard = exit
        return false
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

    val save: (String) -> Unit = { revision ->
        if (session.beginSave()) scope.launch { session.save(files, file.id, revision, onSaved) }
    }
    val snapshot = session.snapshot
    Column(
        modifier =
            Modifier
                .widthIn(
                    max = 900.dp,
                ).fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 16.dp)
                .workspaceEditorKeys(session, save),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        EditorFileHeading(file.relativePath, session.dirty)
        if (snapshot == null) {
            session.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Text(if (session.busy) "Loading file…" else "The file could not be opened.")
            EditorActionRow {
                TextButton(onClick = { loadAttempt++ }, enabled = !session.busy) { ButtonLabel(Icons.Filled.Refresh, "Retry") }
            }
        } else {
            if (snapshot.revision == null) Text("This file is large. Showing a read-only preview.")
            EditorDocumentSurface(session.editing) { EditorDocumentBody(snapshot, session) }
            EditorActions(snapshot, session, save, dismiss)
        }
    }
}

private fun Modifier.workspaceEditorKeys(
    session: WorkspaceTextEditorSession,
    save: (String) -> Unit,
): Modifier =
    onPreviewKeyEvent { key ->
        if (key.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when {
            key.key == Key.S && (key.isCtrlPressed || key.isMetaPressed) ->
                true.also {
                    if (session.conflict == null && session.discard == null) session.snapshot?.revision?.let(save)
                }
            else -> false
        }
    }

@Composable
private fun EditorDocumentBody(
    snapshot: WorkspaceEditorText,
    session: WorkspaceTextEditorSession,
) {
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
        val focus = remember { FocusRequester() }
        LaunchedEffect(focus) { focus.requestFocus() }
        BasicTextField(
            state = session.draftField,
            enabled = !session.busy && session.discard == null && session.conflict == null,
            modifier =
                Modifier.focusRequester(focus).fillMaxWidth().heightIn(min = 200.dp, max = 420.dp).semantics {
                    contentDescription =
                        "File contents"
                },
            cursorBrush = SolidColor(accent),
            outputTransformation = highlighted,
            textStyle =
                MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                ),
        )
    } else {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 200.dp, max = 420.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            SelectionContainer {
                if (snapshot.format == WorkspaceTextEditorFormat.MARKDOWN) {
                    ComposeMarkdown(session.draft, conversationPort = null, clientImagePort = null)
                } else {
                    val display =
                        remember(session.draft, snapshot.format, accent) {
                            highlightWorkspaceEditorText(session.draft, snapshot.format, accent)
                        }
                    Text(display, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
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
    dismiss: () -> Unit,
) {
    val conflict = session.conflict
    val exit = session.discard
    val cancel = { if (session.confirmExit(EditorExit.CANCEL)) session.load(conflict ?: snapshot) }
    EditorFeedback(exit != null, conflict != null, session.error)
    when {
        exit != null -> {
            EditorActionRow {
                modalSecondaryButton("Keep editing", Icons.Filled.Edit) { session.discard = null }
                modalSecondaryButton("Discard changes", Icons.Filled.DeleteOutline) {
                    session.discard = null
                    session.load(conflict ?: snapshot)
                    if (exit == EditorExit.CLOSE) dismiss()
                }
            }
        }
        conflict != null -> {
            EditorActionRow {
                modalSecondaryButton("Cancel", enabled = !session.busy, onClick = cancel)
                TextButton(
                    onClick = { session.load(conflict) },
                ) { ButtonLabel(Icons.Filled.Restore, "Discard draft and load disk version") }
                TextButton(onClick = { conflict.revision?.let(save) }, enabled = conflict.revision != null) {
                    ButtonLabel(Icons.Filled.Save, "Overwrite disk version")
                }
            }
        }
        else -> {
            EditorActionRow {
                if (session.editing) {
                    modalSecondaryButton("Cancel", enabled = !session.busy, onClick = cancel)
                }
                if (!session.editing && snapshot.revision != null) {
                    modalPrimaryButton("Edit", Icons.Filled.Edit, enabled = !session.busy) { session.editing = true }
                }
                if (session.editing) {
                    modalSaveButton("Save", enabled = session.dirty && !session.busy) { snapshot.revision?.let(save) }
                }
            }
        }
    }
}
