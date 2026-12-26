/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 *
 * Navigate the uniquely identified test panel, then click its real Choose button.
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

static BOOL postConfirmationClick(NSOpenPanel *panel) {
    // The remote AppKit view may not expose an in-process NSButton. In an
    // authorized CI desktop, click inside the active panel's lower-right footer.
    if (!CGPreflightPostEventAccess() || !NSApp.isActive || !panel.isOnActiveSpace) {
        return NO;
    }
    NSRect frame = panel.frame;
    NSPoint location = NSMakePoint(NSMaxX(frame) - 48.0, NSMinY(frame) + 22.0);
    if (!NSPointInRect(location, frame)) {
        return NO;
    }
    NSScreen *screen = NSScreen.screens.firstObject;
    if (screen == nil || panel.screen != screen || !NSPointInRect(location, screen.frame)) {
        return NO;
    }
    NSRect mainDisplay = screen.frame;
    CGPoint point = CGPointMake(location.x, NSMaxY(mainDisplay) - location.y);
    CGEventRef down = CGEventCreateMouseEvent(NULL, kCGEventLeftMouseDown, point, kCGMouseButtonLeft);
    CGEventRef up = CGEventCreateMouseEvent(NULL, kCGEventLeftMouseUp, point, kCGMouseButtonLeft);
    if (down == NULL || up == NULL) {
        if (down != NULL) CFRelease(down);
        if (up != NULL) CFRelease(up);
        return NO;
    }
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
    if (postConfirmationClick(panel)) {
        return 6;
    }
    // With no desktop input permission, only target the modal's own event queue.
    return queueReturn(panel) ? 7 : 3;
}
