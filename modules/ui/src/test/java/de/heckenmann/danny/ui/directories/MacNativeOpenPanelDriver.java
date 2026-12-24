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

    static void attempt(Path fixture, String message, boolean accept, BooleanSupplier observed) {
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
            if (label.longValue() == 0L
                    || !message.equals(appKit.toStringViaUTF8(label))
                    || !matchesFixture(appKit, panel, fixture)) {
                return;
            }
            if (!accept) {
                if (observed.getAsBoolean()) {
                    appKit.invoke(panel, "cancel:", panel);
                }
                return;
            }
            // Click the panel's own enabled default control. Calling NSSavePanel.ok:
            // directly is not implemented by current macOS, even if it exposes the selector.
            ID cell = appKit.invoke(panel, "defaultButtonCell");
            if (cell.longValue() == 0L || !appKit.invoke(cell, "isEnabled").booleanValue()) {
                return;
            }
            ID control = appKit.invoke(cell, "controlView");
            if (control.longValue() != 0L
                    && appKit.invoke(control, "isKindOfClass:", appKit.getObjcClass("NSButton")).booleanValue()
                    && appKit.invoke(control, "window").longValue() == panel.longValue()
                    && appKit.invoke(control, "isEnabled").booleanValue()
                    && observed.getAsBoolean()) {
                appKit.invoke(control, "performClick:", control);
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
