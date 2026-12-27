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
#include <unistd.h>

static NSURL *canonicalDirectory(NSURL *url) {
    return url.URLByResolvingSymlinksInPath.URLByStandardizingPath;
}

typedef enum {
    FixtureAXUnavailable,
    FixtureAXWaiting,
    FixtureAXSelected,
    FixtureAXConfirmed,
} FixtureAXResult;

static id axAttribute(AXUIElementRef element, CFStringRef attribute) {
    CFTypeRef value = NULL;
    if (AXUIElementCopyAttributeValue(element, attribute, &value) != kAXErrorSuccess) return nil;
    return CFBridgingRelease(value);
}

static BOOL axEqualsText(AXUIElementRef element, NSString *text) {
    id title = axAttribute(element, kAXTitleAttribute);
    if ([title isKindOfClass:NSString.class] && [title isEqualToString:text]) return YES;
    id value = axAttribute(element, kAXValueAttribute);
    return [value isKindOfClass:NSString.class] && [value isEqualToString:text];
}

// Inspect only the active test application's focused window, with a bounded traversal.
// In particular, do not inspect the desktop, other processes, or the real clipboard.
static void findFixtureRow(AXUIElementRef element, id enclosingRow, NSString *tag,
                           BOOL *matchesTag, NSMutableArray *rows, int depth, int *remaining,
                           CFAbsoluteTime deadline) {
    if (depth > 12 || (*remaining)-- <= 0 || CFAbsoluteTimeGetCurrent() >= deadline) return;
    NSString *role = axAttribute(element, kAXRoleAttribute);
    if ([role isEqualToString:(__bridge NSString *)kAXRowRole]) enclosingRow = (__bridge id)element;
    if (!*matchesTag && axEqualsText(element, tag)) *matchesTag = YES;
    if (enclosingRow != nil && axEqualsText(element, @"danny-native-selected") && ![rows containsObject:enclosingRow]) {
        [rows addObject:enclosingRow];
    }
    if (*remaining <= 0) return;
    CFArrayRef children = NULL;
    if (AXUIElementCopyAttributeValues(element, kAXChildrenAttribute, 0, MIN(48, *remaining), &children) != kAXErrorSuccess) {
        return;
    }
    for (id child in (NSArray *)CFBridgingRelease(children)) {
        if (*remaining <= 0 || CFAbsoluteTimeGetCurrent() >= deadline) break;
        if (CFGetTypeID((__bridge CFTypeRef)child) != AXUIElementGetTypeID()) continue;
        findFixtureRow((__bridge AXUIElementRef)child, enclosingRow, tag, matchesTag, rows, depth + 1, remaining, deadline);
    }
}

int danny_accessible_folder_selection(const char *message) {
    // Same-process AX requests can synchronously reach AWTView, which requires the AppKit thread.
    if (![NSThread isMainThread] || message == NULL ||
        ![NSProcessInfo.processInfo.environment[@"GITHUB_ACTIONS"] isEqualToString:@"true"] ||
        !AXIsProcessTrusted()) return FixtureAXUnavailable;
    @autoreleasepool {
        NSString *tag = [NSString stringWithUTF8String:message];
        // Do not traverse the owner window's accessibility tree before the tagged panel opens.
        NSOpenPanel *panel = (NSOpenPanel *)NSApp.modalWindow;
        if (tag == nil || ![tag hasSuffix:@" select"] || !NSApp.isActive ||
            ![panel isKindOfClass:NSOpenPanel.class] || !panel.isVisible || !panel.isOnActiveSpace ||
            !panel.canChooseDirectories || ![panel.message isEqualToString:tag]) return FixtureAXWaiting;
        if (!panel.isKeyWindow) {
            if (panel.canBecomeKeyWindow) [panel makeKeyWindow];
            return FixtureAXWaiting;
        }
        AXUIElementRef app = AXUIElementCreateApplication(getpid());
        AXUIElementSetMessagingTimeout(app, 0.25f);
        id focusedWindow = axAttribute(app, kAXFocusedWindowAttribute);
        CFRelease(app);
        if (focusedWindow == nil || CFGetTypeID((__bridge CFTypeRef)focusedWindow) != AXUIElementGetTypeID()) {
            return FixtureAXWaiting;
        }
        AXUIElementRef window = (__bridge AXUIElementRef)focusedWindow;
        BOOL matchesTag = NO;
        NSMutableArray *rows = [NSMutableArray array];
        int remaining = 128;
        findFixtureRow(window, nil, tag, &matchesTag, rows, 0, &remaining, CFAbsoluteTimeGetCurrent() + 0.5);
        if (!matchesTag || rows.count != 1) return FixtureAXWaiting;
        AXUIElementRef row = (__bridge AXUIElementRef)rows.firstObject;
        id parent = axAttribute(row, kAXParentAttribute);
        AXUIElementRef container = parent != nil && CFGetTypeID((__bridge CFTypeRef)parent) == AXUIElementGetTypeID()
            ? (__bridge AXUIElementRef)parent : NULL;
        id selectedRows = container == NULL ? nil : axAttribute(container, kAXSelectedRowsAttribute);
        BOOL rowSelected = [axAttribute(row, kAXSelectedAttribute) isEqual:@YES] ||
            ([selectedRows isKindOfClass:NSArray.class] && [selectedRows count] == 1 &&
             [[selectedRows firstObject] isEqual:rows.firstObject]);
        if (!rowSelected) {
            Boolean settable = false;
            if (AXUIElementIsAttributeSettable(row, kAXSelectedAttribute, &settable) == kAXErrorSuccess && settable &&
                AXUIElementSetAttributeValue(row, kAXSelectedAttribute, kCFBooleanTrue) == kAXErrorSuccess) {
                return FixtureAXSelected;
            }
            if (container != NULL) {
                NSArray *selection = @[rows.firstObject];
                if (AXUIElementIsAttributeSettable(container, kAXSelectedRowsAttribute, &settable) == kAXErrorSuccess && settable &&
                    AXUIElementSetAttributeValue(container, kAXSelectedRowsAttribute,
                                                 (__bridge CFArrayRef)selection) == kAXErrorSuccess) {
                    return FixtureAXSelected;
                }
            }
            return FixtureAXWaiting;
        }
        id defaultButton = axAttribute(window, kAXDefaultButtonAttribute);
        if (defaultButton == nil || CFGetTypeID((__bridge CFTypeRef)defaultButton) != AXUIElementGetTypeID()) {
            return FixtureAXWaiting;
        }
        AXUIElementRef button = (__bridge AXUIElementRef)defaultButton;
        if (![axAttribute(button, kAXEnabledAttribute) isEqual:@YES]) return FixtureAXWaiting;
        return AXUIElementPerformAction(button, kAXPressAction) == kAXErrorSuccess ? FixtureAXConfirmed : FixtureAXWaiting;
    }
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
