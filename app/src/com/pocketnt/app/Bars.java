package com.pocketnt.app;

import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

/**
 * Android's own bars, kept away while the desktop is on the screen. A window can put them away once; this puts them away
 * again every time they come back, so that a phone used as a computer has the whole screen and nothing else.
 */
final class Bars {
    private Bars() { }

    static void keepAway(Window w) {
        if (w == null) return;
        Older.wholeScreen(w);
        Older.hideBars(w);
        Root.enforceImmersive(w.getContext());  // with superuser, the system itself keeps the bars off
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = w.getInsetsController();
            if (c != null) c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
        View d = w.getDecorView();
        if (Build.VERSION.SDK_INT >= 30) {
            d.setOnApplyWindowInsetsListener((v, in) -> {
                if (in.isVisible(WindowInsets.Type.systemBars())) v.post(() -> Older.hideBars(w));
                return in;  // the content still gets every inset it asked for
            });
        } else {
            d.setOnSystemUiVisibilityChangeListener(state -> {
                if ((state & (View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION)) !=
                        (View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION)) Older.hideBars(w);
            });
        }
    }
}
