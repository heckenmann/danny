/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 *
 * Select the fixture child and click the enabled default button in the validated AppKit panel.
 */
#import <AppKit/AppKit.h>

static NSRect fixtureItemFrame(id element, NSUInteger depth, NSUInteger *remaining) {
    if (element == nil || depth == 0 || *remaining == 0) {
        return NSZeroRect;
    }
    --*remaining;
    NSString *expected = @"danny-native-selected";
    if ([element respondsToSelector:@selector(accessibilityFrame)]) {
        id title = [element respondsToSelector:@selector(accessibilityTitle)] ? [element accessibilityTitle] : nil;
        id label = [element respondsToSelector:@selector(accessibilityLabel)] ? [element accessibilityLabel] : nil;
        id value = [element respondsToSelector:@selector(accessibilityValue)] ? [element accessibilityValue] : nil;
        if ([expected isEqual:title] || [expected isEqual:label] || [expected isEqual:value]) {
            NSRect frame = [element accessibilityFrame];
            if (!NSIsEmptyRect(frame)) {
                return frame;
            }
        }
    }
    NSArray *children = [element respondsToSelector:@selector(accessibilityVisibleChildren)]
        ? [element accessibilityVisibleChildren] : nil;
    if (children.count == 0 && [element respondsToSelector:@selector(accessibilityChildren)]) {
        children = [element accessibilityChildren];
    }
    if (children.count == 0 && [element respondsToSelector:@selector(accessibilityContents)]) {
        children = [element accessibilityContents];
    }
    if (children.count != 0) {
        for (id child in children) {
            NSRect frame = fixtureItemFrame(child, depth - 1, remaining);
            if (!NSIsEmptyRect(frame)) {
                return frame;
            }
        }
    }
    return NSZeroRect;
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

int danny_confirm_folder_panel(void *candidate) {
    if (![NSThread isMainThread]) {
        return 0;
    }
    NSOpenPanel *panel = (__bridge NSOpenPanel *)candidate;
    if (panel == nil || panel != NSApp.modalWindow || !panel.isVisible || !panel.isKeyWindow ||
        ![panel isKindOfClass:NSOpenPanel.class] || panel.windowNumber <= 0) {
        return 0;
    }
    static __weak NSOpenPanel *panelWithSelectedChild;
    if (panelWithSelectedChild != panel) {
        NSUInteger remaining = 240;
        NSRect screenFrame = fixtureItemFrame(panel, 12, &remaining);
        if (NSIsEmptyRect(screenFrame)) {
            return 4;
        }
        NSPoint screenCenter = NSMakePoint(NSMidX(screenFrame), NSMidY(screenFrame));
        if (queueClick(panel, [panel convertPointFromScreen:screenCenter])) {
            panelWithSelectedChild = panel;
            return 2;
        }
        return 5;
    }
    NSButtonCell *defaultCell = panel.defaultButtonCell;
    NSView *button = defaultCell.controlView;
    if (!defaultCell.isEnabled || button == nil || button.window != panel || button.isHiddenOrHasHiddenAncestor) {
        return 3;
    }
    NSRect rect = [button convertRect:button.bounds toView:nil];
    return queueClick(panel, NSMakePoint(NSMidX(rect), NSMidY(rect))) ? 1 : 3;
}
