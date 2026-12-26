/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 *
 * Navigate the uniquely identified test panel, then confirm via native input.
 */
#import <AppKit/AppKit.h>
#import <ApplicationServices/ApplicationServices.h>
#import <Carbon/Carbon.h>

static NSURL *canonicalDirectory(NSURL *url) {
    return url.URLByResolvingSymlinksInPath.URLByStandardizingPath;
}

static BOOL queueClick(NSOpenPanel *panel, NSPoint location) {
    if (!NSPointInRect(location, panel.contentLayoutRect)) {
        return NO;
    }
    NSTimeInterval timestamp = NSProcessInfo.processInfo.systemUptime;
    NSEvent *down = [NSEvent mouseEventWithType:NSEventTypeLeftMouseDown location:location modifierFlags:0
                                    timestamp:timestamp windowNumber:panel.windowNumber context:nil
                                  eventNumber:0 clickCount:1 pressure:1.0];
    NSEvent *up = [NSEvent mouseEventWithType:NSEventTypeLeftMouseUp location:location modifierFlags:0
                                  timestamp:timestamp windowNumber:panel.windowNumber context:nil
                                eventNumber:0 clickCount:1 pressure:0.0];
    if (down == nil || up == nil) {
        return NO;
    }
    [NSApp postEvent:down atStart:NO];
    [NSApp postEvent:up atStart:NO];
    return YES;
}

static BOOL postConfirmationKey(NSOpenPanel *panel) {
    // On recent macOS versions the actual panel is hosted out of process.
    // Send Return through the authorized desktop input path to the focused
    // modal instead of estimating the position of its confirmation button.
    if (!CGPreflightPostEventAccess() || !NSApp.isActive || !panel.isOnActiveSpace) {
        return NO;
    }
    CGEventRef down = CGEventCreateKeyboardEvent(NULL, kVK_Return, true);
    CGEventRef up = CGEventCreateKeyboardEvent(NULL, kVK_Return, false);
    if (down == NULL || up == NULL) {
        if (down != NULL) CFRelease(down);
        if (up != NULL) CFRelease(up);
        return NO;
    }
    CGEventSetFlags(down, 0);
    CGEventSetFlags(up, 0);
    CGEventPost(kCGHIDEventTap, down);
    CGEventPost(kCGHIDEventTap, up);
    CFRelease(down);
    CFRelease(up);
    return YES;
}

static BOOL queueReturn(NSOpenPanel *panel) {
    NSTimeInterval timestamp = NSProcessInfo.processInfo.systemUptime;
    NSEvent *down = [NSEvent keyEventWithType:NSEventTypeKeyDown location:NSZeroPoint modifierFlags:0
                                  timestamp:timestamp windowNumber:panel.windowNumber context:nil
                                 characters:@"\r" charactersIgnoringModifiers:@"\r" isARepeat:NO keyCode:kVK_Return];
    NSEvent *up = [NSEvent keyEventWithType:NSEventTypeKeyUp location:NSZeroPoint modifierFlags:0
                                timestamp:timestamp windowNumber:panel.windowNumber context:nil
                               characters:@"\r" charactersIgnoringModifiers:@"\r" isARepeat:NO keyCode:kVK_Return];
    if (down == nil || up == nil) {
        return NO;
    }
    [NSApp postEvent:down atStart:NO];
    [NSApp postEvent:up atStart:NO];
    return YES;
}

int danny_confirm_folder_panel(void *candidate, const char *selectedPath) {
    if (![NSThread isMainThread] || selectedPath == NULL) {
        return 0;
    }
    NSOpenPanel *panel = (__bridge NSOpenPanel *)candidate;
    if (panel == nil || panel != NSApp.modalWindow || !panel.isVisible || !panel.isKeyWindow ||
        ![panel isKindOfClass:NSOpenPanel.class] || panel.windowNumber <= 0) {
        return 0;
    }
    NSString *path = [NSString stringWithUTF8String:selectedPath];
    if (path == nil) {
        return 0;
    }
    NSURL *target = canonicalDirectory([NSURL fileURLWithPath:path isDirectory:YES]);
    NSURL *current = canonicalDirectory(panel.directoryURL);
    if (![current.path isEqualToString:target.path]) {
        if (![current.path isEqualToString:target.URLByDeletingLastPathComponent.path]) {
            return 4;
        }
        // The contents of the system panel may live in a remote view, so navigate via
        // the public panel API rather than depending on its accessibility view tree.
        // Leave the modal open: success still requires the real button and picker result.
        panel.directoryURL = target;
        return 2;
    }
    NSButtonCell *defaultCell = panel.defaultButtonCell;
    NSView *button = defaultCell.controlView;
    if (defaultCell.isEnabled && button != nil && button.window == panel && !button.isHiddenOrHasHiddenAncestor) {
        NSRect rect = [button convertRect:button.bounds toView:nil];
        if (queueClick(panel, NSMakePoint(NSMidX(rect), NSMidY(rect)))) {
            return 1;
        }
    }
    if (postConfirmationKey(panel)) {
        return 8;
    }
    // With no desktop input permission, only target the modal's own event queue.
    return queueReturn(panel) ? 7 : 3;
}
