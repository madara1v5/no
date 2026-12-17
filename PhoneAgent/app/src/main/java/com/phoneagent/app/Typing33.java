package com.phoneagent.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.InputMethod;
import android.os.SystemClock;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
final class Typing33 {
    private Typing33() {
    }

    /* True when the keyboard channel has a live input connection. Call only on API 33+. */
    static boolean hasConnection(AccessibilityService accessibilityService) {
        try {
            InputMethod inputMethod = accessibilityService.getInputMethod();
            return inputMethod != null && inputMethod.getCurrentInputConnection() != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /* Polls every 100 ms for up to ms for an input connection. Call only on API 33+. */
    static boolean waitForConnection(AccessibilityService accessibilityService, long ms) throws InterruptedException {
        long end = SystemClock.uptimeMillis() + ms;
        while (!hasConnection(accessibilityService)) {
            if (SystemClock.uptimeMillis() >= end) {
                return false;
            }
            Thread.sleep(100L);
        }
        return true;
    }

    static boolean commit(AccessibilityService accessibilityService, String str, boolean z) {
        InputMethod.AccessibilityInputConnection currentInputConnection;
        try {
            InputMethod inputMethod = accessibilityService.getInputMethod();
            if (inputMethod == null || (currentInputConnection = inputMethod.getCurrentInputConnection()) == null) {
                return false;
            }
            if (z) {
                currentInputConnection.performContextMenuAction(android.R.id.selectAll);
            }
            currentInputConnection.commitText(str, 1, null);
            return true;
        } catch (RuntimeException e) {
            Engine.note("typing through the input channel: " + e);
            return false;
        }
    }
}
