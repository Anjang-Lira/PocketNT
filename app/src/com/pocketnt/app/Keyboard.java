package com.pocketnt.app;

import android.view.WindowManager;

/**
 * Keyboard capture, which lets a game take the keyboard as a game does: added in Android 17. A phone before it has
 * no such thing, and an app built against an older platform cannot name it, so it is asked for by name and left
 * alone where the answer is no.
 */
final class Keyboard {
    private Keyboard() { }

    static void capture(WindowManager.LayoutParams at) {
        try {
            at.getClass().getMethod("setKeyboardCaptureEnabled", boolean.class).invoke(at, true);
        } catch (ReflectiveOperationException | RuntimeException e) {
            // before Android 17
        }
    }
}
