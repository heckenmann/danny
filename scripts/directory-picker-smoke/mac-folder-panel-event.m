/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 *
 * Navigate the tagged fixture panel and send native Return only after it reaches the target.
 */
#import <AppKit/AppKit.h>
#import <ApplicationServices/ApplicationServices.h>
#import <Carbon/Carbon.h>

static NSURL *canonicalDirectory(NSURL *url) {
    return url.URLByResolvingSymlinksInPath.URLByStandardizingPath;
}

static BOOL postConfirmation(void) {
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

int danny_confirm_folder_panel(void *candidate, const char *selectedPath, int stage) {
    if (![NSThread isMainThread] || selectedPath == NULL) return 0;
    NSOpenPanel *panel = (__bridge NSOpenPanel *)candidate;
    if (panel == nil || panel != NSApp.modalWindow || !panel.isVisible ||
        ![panel isKindOfClass:NSOpenPanel.class] || panel.windowNumber <= 0 ||
        !panel.canChooseDirectories || !CGPreflightPostEventAccess() ||
        !NSApp.isActive || !panel.isOnActiveSpace) {
        return 0;
    }
    NSString *path = [NSString stringWithUTF8String:selectedPath];
    if (path == nil) return 0;
    NSURL *target = canonicalDirectory([NSURL fileURLWithPath:path isDirectory:YES]);
    NSURL *current = canonicalDirectory(panel.directoryURL);
    if (stage == 0) {
        if (![current.path isEqualToString:target.URLByDeletingLastPathComponent.path]) return 4;
        // The remote Go to Folder sheet does not expose a reliable readiness signal
        // to this process. Navigate via the public panel API; do not complete the modal.
        panel.directoryURL = target;
        return 5;
    }
    if (stage != 3 || ![current.path isEqualToString:target.path]) return 4;
    if (!panel.isKeyWindow) {
        if (panel.canBecomeKeyWindow) [panel makeKeyWindow];
        return 2;
    }
    return postConfirmation() ? 8 : 3;
}
