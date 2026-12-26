# UC-0000164: Read a Managed PDF

## Goal

Read a managed PDF from the Files panel, navigate its pages, and explicitly access embedded files without running document actions.

## Primary Actor

Desktop user; the main agent for explicit attachment operations.

## Preconditions

- The PDF is a readable, managed workspace file.
- The installed Linux or macOS application includes the PDFium renderer bundle and an available isolation launcher.

## Main Flow

1. The user opens a managed PDF from Files.
2. The viewer stages a private snapshot using the managed file ID.
3. PDFium returns page dimensions and draws visible tiles on demand through the toolkit-neutral viewer port.
4. The user navigates with previous/next or a page number, zooms, fits the page or width, scrolls the zoomed page, or closes the viewer. Closing deletes the snapshot.
5. To access embedded files, the model requests a metadata list and explicitly selects one attachment.
6. The server verifies the source revision and permission before copying a selected attachment to a new managed file. It never uses an embedded name as a filesystem path or launches an attachment.

## Alternative Flow

- Unknown, corrupt or encrypted input fails with a bounded error; metadata and page renders do not execute actions.
- If the staged revision changes or disappears, opening a new viewer session fails cleanly instead of retaining a workspace file handle.
- Unsupported attachment filters, external streams and oversized bodies are rejected. Nested files are not expanded automatically.

## Tool Calls

- None for viewing and navigation.
- `workspace:file listPdfAttachments` lists embedded attachment metadata after an explicit model request.
- `workspace:file importPdfAttachment` imports one explicitly selected attachment after an explicit model request.

## Code Entry Points

- `PdfManagedDocument` owns the bounded snapshot and tile cache.
- `PdfiumWorker` provides native rendering without form actions or scripting.
- `PdfAttachmentWorker` lists and reads attachments independently with PDFBox and an 8 MiB body limit.

## Library Decision

PDFium is the page parser and raster renderer because it provides native, multi-platform PDF rendering behind the narrow `PdfViewerPort` and `PdfViewerDocument` boundary. The viewer UI only plans visible tiles and displays their pixels. Existing PDFBox use remains for text extraction and attachment metadata; issue #15 does not provide an interactive page renderer to reuse. Linux and macOS application packages ship the matching PDFium viewer bundle behind platform-specific process launchers. Windows viewer integration remains incomplete because a supported and verified isolated worker launcher is not available yet.

## Acceptance Criteria

- Opening, navigation and cleanup work through the actual Files workflow on Linux.
- Explicit model attachment access preserves the existing authorization and revision boundaries.
- macOS viewer packaging and launcher are implemented; the native package smoke remains to be verified.
- Windows viewer integration and verification remain open.
