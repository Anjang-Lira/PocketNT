package com.pocketnt.app;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * What the app says when it ends before it can say anything: a line when the process starts, and the stack of what
 * killed it. Both go into the app's own files, and onto the phone's Downloads folder, which a file manager can open and
 * anyone can send on, without a cable and without a system log.
 */
final class Crash {
    private static volatile Context app;

    private Crash() { }

    /** Called as early as the platform allows, so that a death anywhere after it leaves a mark. */
    static void watch(Context ctx) {
        if (app != null) return;
        app = ctx.getApplicationContext();
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            note(t, e);
            if (previous != null) previous.uncaughtException(t, e);
        });
    }

    /** A line in the same file, for the steps that come before a crash. */
    static void mark(String what) {
        Context ctx = app;
        if (ctx == null) return;
        String text = String.format(java.util.Locale.ROOT,
                "PocketNT %s, %s, Android %d, %s\n[%d] %s\n",
                Updates.version(ctx), Host.abi(), Build.VERSION.SDK_INT, Build.MODEL,
                android.os.SystemClock.uptimeMillis() / 1000, what);
        keep(text.getBytes(StandardCharsets.UTF_8), false);
    }

    private static void note(Thread t, Throwable e) {
        try {
            StringWriter s = new StringWriter();
            s.write(String.format(java.util.Locale.ROOT, "PocketNT %s, %s, Android %d, %s\n",
                    app == null ? "?" : Updates.version(app), Host.abi(), Build.VERSION.SDK_INT, Build.MODEL));
            s.write("crashed in thread " + t.getName() + "\n\n");
            e.printStackTrace(new PrintWriter(s));
            keep(s.toString().getBytes(StandardCharsets.UTF_8), true);
        } catch (Throwable ignored) {
            // nothing left to do about it
        }
    }

    /** The app's own copy always; Downloads too, where a file manager can reach it. */
    private static void keep(byte[] bytes, boolean replace) {
        Context ctx = app;
        if (ctx == null) return;
        try {
            Files.write(new File(ctx.getFilesDir(), "crash.txt").toPath(), bytes,
                    replace ? new java.nio.file.OpenOption[] {java.nio.file.StandardOpenOption.CREATE,
                            java.nio.file.StandardOpenOption.TRUNCATE_EXISTING}
                            : new java.nio.file.OpenOption[] {java.nio.file.StandardOpenOption.CREATE,
                            java.nio.file.StandardOpenOption.APPEND});
        } catch (Throwable ignored) {
            // the internal one is a convenience
        }
        if (Build.VERSION.SDK_INT < 29) return;
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, "PocketNT-crash.txt");
            v.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri at = ctx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (at == null) return;
            try (OutputStream out = ctx.getContentResolver().openOutputStream(at, "w")) {
                if (out != null) out.write(bytes);
            }
        } catch (Throwable ignored) {
            // Downloads is not always writable; the internal copy stays
        }
    }
}
