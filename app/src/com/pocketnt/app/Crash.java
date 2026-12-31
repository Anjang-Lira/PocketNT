package com.pocketnt.app;

import android.content.Context;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Keeps what killed the app in a file, so that a session that never came as far as showing anything can still say why:
 * files/crash.txt inside the app, which `adb shell run-as com.pocketnt.app cat files/crash.txt` reads.
 */
final class Crash {
    private static volatile Context app;

    private Crash() { }

    static void watch(Context ctx) {
        if (app != null) return;
        app = ctx.getApplicationContext();
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            write(t, e);
            if (previous != null) previous.uncaughtException(t, e);
        });
    }

    private static void write(Thread t, Throwable e) {
        try {
            StringWriter s = new StringWriter();
            s.write("PocketNT crash, thread " + t.getName() + "\n");
            s.write("processor " + Host.abi() + ", Android " + android.os.Build.VERSION.SDK_INT + "\n\n");
            e.printStackTrace(new PrintWriter(s));
            Files.write(new File(app.getFilesDir(), "crash.txt").toPath(), s.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
            // nothing left to do about it
        }
    }
}
