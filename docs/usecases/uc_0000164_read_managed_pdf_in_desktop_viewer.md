# UC-0000164: Read a Managed PDF

## Goal

Read a PDF from the Files panel and explicitly access embedded files without running document actions.

## Primary Actor

Desktop user; the main agent for explicit attachment operations.

## Preconditions

- The PDF is a readable, managed workspace file.
- Rendering and attachment decoding run in separate, bounded workers.

## Main Flow

1. The user opens a managed PDF from Files.
2. The viewer stages a private snapshot using the managed file ID.
3. The native renderer returns page dimensions and draws visible tiles on demand.
4. The user navigates, zooms, fits the page, or closes the viewer. Closing deletes the snapshot.
5. To access embedded files, the model requests a metadata list and explicitly selects one attachment.
6. The server verifies the source revision and permission before copying a selected attachment to a new managed file. It never uses an embedded name as a filesystem path or launches an attachment.

## Alternative Flow

- Unknown, corrupt or encrypted input fails with a bounded error; metadata and page renders do not execute actions.
- Unsupported attachment filters, external streams and oversized bodies are rejected. Nested files are not expanded automatically.

## Tool Calls

- None for viewing and navigation.
- Planned: explicit model list and managed import actions. Worker operations alone do not expose an agent tool.

## Code Entry Points

- `PdfManagedDocument` owns the bounded snapshot and tile cache.
- `PdfiumWorker` provides native rendering without form actions or scripting.
- `PdfAttachmentWorker` lists and reads attachments independently with PDFBox and an 8 MiB body limit.

## Acceptance Criteria

- Opening, navigation and cleanup work through the actual Files workflow on supported platforms.
- Explicit model attachment access preserves the existing authorization and revision boundaries.
- Product UI integration, platform packaging and OS isolation, and model tool plumbing are outstanding in the initial worker foundation.
