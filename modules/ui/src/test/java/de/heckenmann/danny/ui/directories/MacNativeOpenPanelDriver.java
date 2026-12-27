/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.directories;

import com.sun.jna.Function;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import io.github.vinceglb.filekit.dialogs.platform.mac.foundation.Foundation;
import io.github.vinceglb.filekit.dialogs.platform.mac.foundation.ID;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Drives the active, uniquely tagged AppKit panel in this test process, on its own UI thread. */
final class MacNativeOpenPanelDriver {
    private MacNativeOpenPanelDriver() {}

    enum AccessibleSelection {
        UNAVAILABLE, WAITING, SELECTED, CONFIRMED
    }

    static AccessibleSelection selectAccessibleFixture(String message) {
        var result = new AtomicInteger();
        // Same-process AX queries call into Cocoa AWT on the caller's thread.
        Foundation.INSTANCE.executeOnMainThread(true, true,
                () -> result.set(Confirm.SELECT_ACCESSIBLE_FIXTURE.invokeInt(new Object[] {message})));
        return switch (result.get()) {
            case 1 -> AccessibleSelection.WAITING;
            case 2 -> AccessibleSelection.SELECTED;
            case 3 -> AccessibleSelection.CONFIRMED;
            default -> AccessibleSelection.UNAVAILABLE;
        };
    }

    static void attempt(
            Path fixture, String message, boolean accept, int stage, BooleanSupplier observed, Consumer<String> evidence) {
        Path selected = fixture.resolve("danny-native-selected");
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
            if (label.longValue() == 0L || !message.equals(appKit.toStringViaUTF8(label))) {
                return;
            }
            Path directory = currentDirectory(appKit, panel);
            String location = directory == null ? "none"
                    : matchesFixture(fixture, directory) ? "parent"
                    : matchesFixture(selected, directory) ? "target" : "other";
            String state = "stage=" + (accept ? stage : "cancel")
                    + ", directory=" + location
                    + ", appActive=" + appKit.invoke(app, "isActive").booleanValue()
                    + ", keyWindow=" + appKit.invoke(panel, "isKeyWindow").booleanValue()
                    + ", canChooseDirectories=" + appKit.invoke(panel, "canChooseDirectories").booleanValue();
            // Report the tagged panel even when its directory is not safe to drive.
            if (!location.equals("parent") && !location.equals("target")) {
                evidence.accept(state + ", dispatch=not-at-fixture");
                return;
            }
            if (!accept) {
                if (observed.getAsBoolean()) {
                    evidence.accept(state + ", dispatch=cancel");
                    appKit.invoke(panel, "cancel:", panel);
                }
                return;
            }
            int dispatch = Confirm.ACTIVATE_PANEL.invokeInt(new Object[] {new Pointer(panel.longValue()), selected.toString(), stage});
            evidence.accept(state + ", selectionDispatch=" + dispatch);
            if (dispatch == stage + 5) {
                observed.getAsBoolean();
            }
        });
    }

    private static final class Confirm {
        private static final NativeLibrary LIBRARY =
                NativeLibrary.getInstance(Objects.requireNonNull(System.getenv("DANNY_NATIVE_MAC_FOLDER_DRIVER")));
        private static final Function ACTIVATE_PANEL =
                LIBRARY.getFunction("danny_confirm_folder_panel");
        private static final Function SELECT_ACCESSIBLE_FIXTURE =
                LIBRARY.getFunction("danny_accessible_folder_selection");
    }

    private static Path currentDirectory(Foundation appKit, ID panel) {
        ID directory = appKit.invoke(panel, "directoryURL");
        if (directory.longValue() == 0L) {
            return null;
        }
        ID path = appKit.invoke(directory, "path");
        return path.longValue() == 0L ? null : Path.of(appKit.toStringViaUTF8(path));
    }

    private static boolean matchesFixture(Path fixture, Path directory) {
        try {
            return Files.isSameFile(fixture, directory);
        } catch (IOException ignored) {
            return false;
        }
    }
}
