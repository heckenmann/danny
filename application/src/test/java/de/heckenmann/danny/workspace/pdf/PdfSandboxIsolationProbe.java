/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** A trusted test fixture that asserts the worker namespace cannot reach host resources. */
public final class PdfSandboxIsolationProbe {
    private PdfSandboxIsolationProbe() {}

    /** Checks only the synthetic sibling, mounted input, and network namespace identity. */
    public static void main(String[] args) throws IOException {
        var input = Path.of("/input/document.pdf");
        if (!Files.readString(input).equals("pdf sandbox fixture")) {
            throw new IllegalStateException("The selected fixture was not mounted");
        }
        if (!Files.notExists(Path.of(args[0]))) {
            throw new IllegalStateException("The host-only sibling is visible");
        }
        var actualNetwork = Files.readSymbolicLink(Path.of("/proc/self/ns/net")).toString();
        if (actualNetwork.equals(args[1])) {
            throw new IllegalStateException("The worker shares the host network namespace");
        }
        try {
            Files.writeString(input, "unwanted write", StandardOpenOption.APPEND);
        } catch (IOException expected) {
            return;
        }
        throw new IllegalStateException("The staged input is writable");
    }
}
