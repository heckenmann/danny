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
    // Let the modal run loop route this key to the panel's responder. Calling
    // sendEvent directly from our main-thread callback can bypass that routing.
    // This queues an input event; it does not force the modal result.
    [NSApp postEvent:event atStart:NO];
    return 1;
}
