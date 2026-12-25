/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 *
 * Dispatch a Return key to the test process's validated AppKit panel only.
 */
#import <AppKit/AppKit.h>
#import <Carbon/Carbon.h>

int danny_confirm_folder_panel(void *candidate) {
    if (![NSThread isMainThread]) {
        return 0;
    }
    NSWindow *panel = (__bridge NSWindow *)candidate;
    if (panel == nil || panel != NSApp.modalWindow || !panel.isVisible ||
        ![panel isKindOfClass:NSOpenPanel.class] || panel.windowNumber <= 0) {
        return 0;
    }
    NSEvent *event = [NSEvent keyEventWithType:NSEventTypeKeyDown
                                     location:NSZeroPoint
                                modifierFlags:0
                                    timestamp:NSProcessInfo.processInfo.systemUptime
                                 windowNumber:panel.windowNumber
                                      context:nil
                                   characters:@"\r"
                  charactersIgnoringModifiers:@"\r"
                                    isARepeat:NO
                                      keyCode:kVK_Return];
    if (event == nil) {
        return 0;
    }
    // Normal AppKit key handling on this window, not a system-wide injected key or modal result.
    if ([panel performKeyEquivalent:event]) {
        return 1;
    }
    [panel sendEvent:event];
    return 2;
}
