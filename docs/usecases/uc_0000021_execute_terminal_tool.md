# UC-0000021: Execute Terminal Tool

## Goal

Allow an enabled agent to run terminal commands from a controlled workspace context.

## Primary Actor

Enabled sub-agent or main orchestration policy where allowed.

## Preconditions

- The user has confirmed Terminal Access in the UI for the application server.
- The requesting agent has access to the terminal tool. Sandboxed mode requires a working Bubblewrap sandbox on Linux x86-64. Unrestricted mode requires a native shell on Linux, macOS or Windows.
- The command is provided as JSON input with `target` set to `server`.

## Terminal access consent

1. The desktop user opens **Settings > Terminal Access** or reaches the optional **Terminal Access** step in [onboarding](uc_0000114_first_run_provider_onboarding.md).
2. The access mode is Disabled until the user confirms consent. Selecting Sandboxed on a supported server opens the [internal confirmation dialog](uc_0000071_confirm_destructive_action_in_internal_modal.md) with the execution notice, directory access modes, and risks.
3. The user can scroll the notice and directory list, acknowledge the risks, and select **Enable terminal**. Cancel and Escape dismiss the confirmation and leave consent off.
4. The dedicated server consent setting controls terminal availability alongside the requesting agent's applicable tool and task permissions. A legacy `terminal` entry in `tools.disabled.global` has no effect on dedicated consent.
5. The user can explicitly select **Unrestricted access** and confirm that commands inherit all operating-system permissions and environment access of the server account, including Docker daemon access when authorized by the OS. Existing sandbox consent never enables unrestricted access automatically. The user can switch back to sandboxed mode when available. Mode changes stop tracked executions before enabling the new mode.
6. The model can explain the modes, risks and the Settings > Terminal Access > Access mode selection, but may not change or bypass consent through model-facing tools, files, or database access.
7. Selecting Disabled revokes consent, stops active server terminal executions, and rejects subsequent launches, including calls through previously issued callbacks.

## Main Flow

1. The model calls the terminal tool.
2. The common tool registry validates the optional `timeoutSeconds` runtime field and creates the execution deadline.
3. The application passes the complete command string verbatim to Bash inside the sandbox, or to the native server shell in unrestricted mode (Bash on Linux/macOS, cmd.exe on Windows), with the managed workspace or selected server grant as the working context.
4. A timeout, cancellation, or access-mode change terminates the tracked shell and its inherited execution group. Unrestricted mode uses POSIX process groups or Windows Job Objects. Deliberately detached services and external Docker resources are outside the tracked execution group.
5. Output, exit status, or a normalized timeout result is returned.

The sandbox exposes installed system commands and supporting files from selected Linux runtime directories, mounted read-only.
It omits runtime mounts that overlap Danny's protected configuration or server data directories, including symbolic aliases.
The sandbox applies the grant's access mode and provides a private temporary directory and an isolated network namespace.
A server grant mode change or revocation
stops the terminal executions that use that grant before the authorization change is saved. See [UC-0000108](uc_0000108_grant_directory_access.md).

## Result

Agents can inspect or operate on the local workspace when explicitly permitted.

## Tool Calls

- `terminal`: execute an allowed command. The registry-owned `timeoutSeconds` field is optional and works identically for every tool.

## Code Entry Points

- `de.heckenmann.danny.agent.tools.TerminalTool`
- `de.heckenmann.danny.agent.tools.ToolSupport`
- `de.heckenmann.danny.agent.LinuxServerTerminalBackend`
- `de.heckenmann.danny.agent.ServerTerminalConsent`
- `de.heckenmann.danny.ui.settings.agent.TerminalAccessPage`

## Acceptance Criteria

- The command result is bounded and structured.
- The tool is unavailable when disabled for the agent.
- The risk checkbox is reachable for long grant lists and the dialog footer remains visible in Settings and onboarding.
- The Bash command string preserves whitespace, multiline scripts, and shell operators.
- Sandboxed system mounts exclude protected server data, and execution honors the selected server grant mode. Unrestricted access inherits the server account permissions and can access resources beyond the selected working directory.
- The terminal tool does not impose a separate default timeout or maximum.
