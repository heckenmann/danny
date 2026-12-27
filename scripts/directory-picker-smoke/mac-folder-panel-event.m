/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 *
 * Navigate through the real system path field, then confirm the selection.
 */
#import <AppKit/AppKit.h>
#import <ApplicationServices/ApplicationServices.h>
#import <Carbon/Carbon.h>

static NSURL *canonicalDirectory(NSURL *url) {
    return url.URLByResolvingSymlinksInPath.URLByStandardizingPath;
}

static NSInteger fixturePasteboardChange = -1;

void danny_clear_folder_fixture_pasteboard(void) {
    if (![NSThread isMainThread] || fixturePasteboardChange < 0) return;
    NSPasteboard *pasteboard = NSPasteboard.generalPasteboard;
    if (pasteboard.changeCount == fixturePasteboardChange) [pasteboard clearContents];
    fixturePasteboardChange = -1;
}

static BOOL postNativeKey(CGKeyCode code, CGEventFlags flags) {
    CGEventRef down = CGEventCreateKeyboardEvent(NULL, code, true);
    CGEventRef up = CGEventCreateKeyboardEvent(NULL, code, false);
    if (down == NULL || up == NULL) {
        if (down != NULL) CFRelease(down);
        if (up != NULL) CFRelease(up);
        return NO;
    }
    CGEventSetFlags(down, flags);
    CGEventSetFlags(up, 0);
    CGEventPost(kCGHIDEventTap, down);
    CGEventPost(kCGHIDEventTap, up);
    CFRelease(down);
    CFRelease(up);
    return YES;
}

static BOOL pasteFixturePath(NSString *path) {
    // This driver only runs on a disposable Actions desktop. Never read or log its clipboard.
    NSPasteboard *pasteboard = NSPasteboard.generalPasteboard;
    fixturePasteboardChange = [pasteboard clearContents];
    if (![pasteboard setString:path forType:NSPasteboardTypeString]) return NO;
    fixturePasteboardChange = pasteboard.changeCount;
    return postNativeKey(kVK_ANSI_A, kCGEventFlagMaskCommand) &&
           postNativeKey(kVK_ANSI_V, kCGEventFlagMaskCommand);
}

int danny_confirm_folder_panel(void *candidate, const char *selectedPath, int stage) {
    if (![NSThread isMainThread] || selectedPath == NULL ||
        ![NSProcessInfo.processInfo.environment[@"GITHUB_ACTIONS"] isEqualToString:@"true"]) return 0;
    NSOpenPanel *panel = (__bridge NSOpenPanel *)candidate;
    if (panel == nil || panel != NSApp.modalWindow || !panel.isVisible ||
        ![panel isKindOfClass:NSOpenPanel.class] || panel.windowNumber <= 0 ||
        !panel.canChooseDirectories ||
        !CGPreflightPostEventAccess() || !NSApp.isActive || !panel.isOnActiveSpace) {
        return 0;
    }
    NSString *path = [NSString stringWithUTF8String:selectedPath];
    if (![path.lastPathComponent isEqualToString:@"danny-native-selected"]) return 0;
    NSURL *target = canonicalDirectory([NSURL fileURLWithPath:path isDirectory:YES]);
    NSURL *current = canonicalDirectory(panel.directoryURL);
    BOOL inParent = [current.path isEqualToString:target.URLByDeletingLastPathComponent.path];
    BOOL inTarget = [current.path isEqualToString:target.path];
    // Do not submit a final Return until AppKit has reached the selected fixture directory.
    if (stage == 3 ? !inTarget : !inParent) return 4;

    // Cancellation may leave the owner key. Ask the verified fixture panel to take focus,
    // then wait for AppKit to acknowledge it before posting any native keyboard events.
    // The remote Go to Folder sheet may hold keyboard focus during stages 1–2.
    if ((stage == 0 || stage == 3) && !panel.isKeyWindow) {
        if (panel.canBecomeKeyWindow) [panel makeKeyWindow];
        return 2;
    }
    // Do not feed the path to the parent panel before the system sheet takes keyboard focus.
    if ((stage == 1 || stage == 2) && panel.isKeyWindow) return 9;

    switch (stage) {
        case 0:
            return postNativeKey(kVK_ANSI_G, kCGEventFlagMaskCommand | kCGEventFlagMaskShift) ? 5 : 3;
        case 1:
            return pasteFixturePath(target.path) ? 6 : 3;
        case 2:
            return postNativeKey(kVK_Return, 0) ? 7 : 3;
        case 3:
            return postNativeKey(kVK_Return, 0) ? 8 : 3;
        default:
            return 0;
    }
}
