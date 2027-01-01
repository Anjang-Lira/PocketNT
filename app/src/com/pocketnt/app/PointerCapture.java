package com.pocketnt.app;

import android.view.View;

/**
 * The way of asking for the pointer that keeps a trackpad's fingers as fingers, added in Android 17 as
 * View.requestPointerCapture(int) with View.POINTER_CAPTURE_MODE_ABSOLUTE, which is 1 beside the 0 of the way that was
 * there before. An app built against an older platform cannot name either, so it is asked for by name, and where the
 * answer is no the pointer is asked for the way every Android has known.
 */
final class PointerCapture {
    private PointerCapture() { }

    static void request(View v) {
        try {
            View.class.getMethod("requestPointerCapture", int.class).invoke(v, 1);
        } catch (ReflectiveOperationException | RuntimeException e) {
            v.requestPointerCapture();
        }
    }
}
