/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.directories;

import io.github.vinceglb.filekit.dialogs.platform.mac.foundation.Foundation;
import io.github.vinceglb.filekit.dialogs.platform.mac.foundation.ID;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;

/** Drives the active, uniquely tagged AppKit panel in this test process, on its own UI thread. */
final class MacNativeOpenPanelDriver {
    private MacNativeOpenPanelDriver() {}

    static void attempt(Path fixture, String message, String action, BooleanSupplier observed) {
        if (!"ok:".equals(action) && !"cancel:".equals(action)) {
            throw new IllegalArgumentException("Expected a documented panel action");
        }
        var appKit = Foundation.INSTANCE;
        appKit.executeOnMainThread(true, false, () -> {
            ID app = appKit.invoke("NSApplication", "sharedApplication");
            ID panel = appKit.invoke(app, "modalWindow");
            if (panel.longValue() == 0L
                    || !appKit.invoke(panel, "isKindOfClass:", appKit.getObjcClass("NSOpenPanel")).booleanValue()
                    || !appKit.invoke(panel, "isVisible").booleanValue()) {
                return;
            }
            ID label = appKit.invoke(panel, "message");
            if (label.longValue() != 0L
                    && message.equals(appKit.toStringViaUTF8(label))
                    && matchesFixture(appKit, panel, fixture)
                    && observed.getAsBoolean()) {
                // Use NSSavePanel's own action and validation, never a fabricated modal response.
                appKit.invoke(panel, action, panel);
            }
        });
    }

    private static boolean matchesFixture(Foundation appKit, ID panel, Path fixture) {
        ID directory = appKit.invoke(panel, "directoryURL");
        if (directory.longValue() == 0L) {
            return false;
        }
        ID path = appKit.invoke(directory, "path");
        try {
            return path.longValue() != 0L && Files.isSameFile(fixture, Path.of(appKit.toStringViaUTF8(path)));
        } catch (IOException ignored) {
            return false;
        }
    }
}
