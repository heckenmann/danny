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
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Drives the active, uniquely tagged AppKit panel in this test process, on its own UI thread. */
final class MacNativeOpenPanelDriver {
    private MacNativeOpenPanelDriver() {}

    static void attempt(
            Path fixture, String message, boolean accept, boolean confirm, BooleanSupplier observed, Consumer<String> evidence) {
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
            if (label.longValue() == 0L
                    || !message.equals(appKit.toStringViaUTF8(label))
                    || (!matchesFixture(appKit, panel, fixture) && !matchesFixture(appKit, panel, selected))) {
                return;
            }
            String state = "appActive=" + appKit.invoke(app, "isActive").booleanValue()
                    + ", keyWindow=" + appKit.invoke(panel, "isKeyWindow").booleanValue()
                    + ", canChooseDirectories=" + appKit.invoke(panel, "canChooseDirectories").booleanValue();
            if (!accept) {
                if (observed.getAsBoolean()) {
                    evidence.accept(state + ", dispatch=cancel");
                    appKit.invoke(panel, "cancel:", panel);
                }
                return;
            }
            int dispatch = Confirm.ACTIVATE_PANEL.invokeInt(new Object[] {new Pointer(panel.longValue()), selected.toString(), confirm ? 1 : 0});
            evidence.accept(state + ", selectionDispatch=" + dispatch);
            if (dispatch == 8 || dispatch == 9) {
                observed.getAsBoolean();
            }
        });
    }

    private static final class Confirm {
        private static final Function ACTIVATE_PANEL =
                NativeLibrary.getInstance(Objects.requireNonNull(System.getenv("DANNY_NATIVE_MAC_FOLDER_DRIVER")))
                        .getFunction("danny_confirm_folder_panel");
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
