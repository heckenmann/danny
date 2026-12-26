/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 *
 * Select the fixture child in the actual native list, then confirm the selection.
 */
#import <AppKit/AppKit.h>
#import <ApplicationServices/ApplicationServices.h>
#import <Carbon/Carbon.h>

static NSURL *canonicalDirectory(NSURL *url) {
    return url.URLByResolvingSymlinksInPath.URLByStandardizingPath;
}

static BOOL postNativeKey(NSOpenPanel *panel, CGKeyCode code) {
    // The visible file list belongs to a remote AppKit view. Use authorized
    // desktop input, and only while this fixture modal retains focus.
    if (!CGPreflightPostEventAccess() || !NSApp.isActive || !panel.isOnActiveSpace) {
        return NO;
    }
    CGEventRef down = CGEventCreateKeyboardEvent(NULL, code, true);
    CGEventRef up = CGEventCreateKeyboardEvent(NULL, code, false);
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

int danny_confirm_folder_panel(void *candidate, const char *selectedPath, int confirm) {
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
    if (![current.path isEqualToString:target.URLByDeletingLastPathComponent.path]) {
        return 4;
    }
    // The fixture contains one child, named danny-native-selected. Select it
    // in the actual file list via type selection before confirming.
    CGKeyCode key = confirm ? kVK_Return : kVK_ANSI_D;
    return postNativeKey(panel, key) ? (confirm ? 8 : 9) : 3;
}
