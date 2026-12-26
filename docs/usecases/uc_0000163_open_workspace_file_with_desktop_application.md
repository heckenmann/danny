# UC-0000163: Open a Workspace File With a Desktop Application

## Goal

Open a completed managed workspace document in an installed desktop application without handing it the server path or changing the workspace original.

## Primary Actor

Desktop user.

## Preconditions

- The Files panel shows a completed managed file that the user can read.
- The desktop platform can query installed file associations.
- A compatible application is installed to open the document.

## Main Flow

1. The user opens the file's action menu and chooses **Open with…**.
2. Danny explains that another app will receive a temporary local copy. Edits to that copy are not written back; the user can save them separately through the external application.
3. Only after the user confirms, Danny streams the authorized document into a new private client-local temporary directory and closes the managed read ticket.
4. Danny shows the file name and its associated applications in the workspace window. The user selects an app from the list or browses for an application with the native file picker, then selects Open copy. Cancelling leaves the document unopened.
5. The selected application receives exactly the client-local copy. Existing in-app open and preview actions are unchanged.

## Result

The chosen application opens the temporary copy only. Its lifetime is subject to the desktop's temporary-file policy. It is not a permanent export or an editing channel back to the workspace.

## Tool Calls

- None. The Files panel handles this user-initiated operation; no agent tool can launch a desktop application.

## Code Entry Points

- `de.heckenmann.danny.ui.files.FilesPanel`
- `de.heckenmann.danny.ui.files.WorkspaceExternalApplication`
- `de.heckenmann.danny.desktop.DesktopWorkspaceApplicationChooser`
- `de.heckenmann.danny.protocol.WorkspaceFilePort`

## Acceptance Criteria

- A compatible application can open a completed document on Windows, macOS, and Linux. Its association comes from the desktop, not from an arbitrary supplied command.
- No file is streamed before explicit consent. Cancelling the app chooser or failing to open the copy removes it.
- Active downloads, missing files, unrecognized document names, and executable or shortcut filenames never launch an app through this action.
- With no associated application, Danny explains this and still offers to browse for a local application on the client.
- The native picker accepts a macOS application bundle, a Windows executable, or a Linux executable.
- The operation never installs an application or changes application defaults.
- No server path or original file is passed to the desktop launcher.
- Agent tools cannot use this action.
