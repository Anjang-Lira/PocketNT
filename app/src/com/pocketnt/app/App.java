package com.pocketnt.app;

import android.app.Application;

/** Before any window: the mark that says the process started at all, and the handler for when it does not go on. */
public final class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Crash.watch(this);
        Crash.mark("the app started");
    }
}
