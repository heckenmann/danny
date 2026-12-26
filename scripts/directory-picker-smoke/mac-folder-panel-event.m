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

static BOOL postNativeKey(CGKeyCode code, CGEventFlags flags, NSString *text) {
    CGEventRef down = CGEventCreateKeyboardEvent(NULL, code, true);
    CGEventRef up = CGEventCreateKeyboardEvent(NULL, code, false);
    if (down == NULL || up == NULL) {
        if (down != NULL) CFRelease(down);
        if (up != NULL) CFRelease(up);
        return NO;
    }
    CGEventSetFlags(down, flags);
    CGEventSetFlags(up, 0);
    if (text != nil) {
        UniChar buffer[16];
        NSCAssert(text.length <= 16, @"Expected a bounded fixture path segment");
        [text getCharacters:buffer range:NSMakeRange(0, text.length)];
        CGEventKeyboardSetUnicodeString(down, text.length, buffer);
    }
    CGEventPost(kCGHIDEventTap, down);
    CGEventPost(kCGHIDEventTap, up);
    CFRelease(down);
    CFRelease(up);
    return YES;
}

static BOOL typeFixturePath(NSString *path) {
    if (!postNativeKey(kVK_ANSI_A, kCGEventFlagMaskCommand, nil)) return NO;
    for (NSUInteger i = 0; i < path.length;) {
        NSRange range = [path rangeOfComposedCharacterSequenceAtIndex:i];
        if (range.length > 16 || !postNativeKey(kVK_ANSI_A, 0, [path substringWithRange:range])) return NO;
        i = NSMaxRange(range);
    }
    return YES;
}

int danny_confirm_folder_panel(void *candidate, const char *selectedPath, int stage) {
    if (![NSThread isMainThread] || selectedPath == NULL) return 0;
    NSOpenPanel *panel = (__bridge NSOpenPanel *)candidate;
    if (panel == nil || panel != NSApp.modalWindow || !panel.isVisible ||
        ![panel isKindOfClass:NSOpenPanel.class] || panel.windowNumber <= 0 ||
        !CGPreflightPostEventAccess() || !NSApp.isActive || !panel.isOnActiveSpace) {
        return 0;
    }
    NSString *path = [NSString stringWithUTF8String:selectedPath];
    if (path == nil) return 0;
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

    switch (stage) {
        case 0:
            return postNativeKey(kVK_ANSI_G, kCGEventFlagMaskCommand | kCGEventFlagMaskShift, nil) ? 5 : 3;
        case 1:
            return typeFixturePath(target.path) ? 6 : 3;
        case 2:
            return postNativeKey(kVK_Return, 0, nil) ? 7 : 3;
        case 3:
            return postNativeKey(kVK_Return, 0, nil) ? 8 : 3;
        default:
            return 0;
    }
}
