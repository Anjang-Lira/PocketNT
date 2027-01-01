package com.pocketnt.app;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.concurrent.TimeUnit;

/**
 * Undoing what an earlier build of this app did to a rooted phone.
 *
 * That build wrote {@code settings put global policy_control immersive.full=com.pocketnt.app} and, the moment the desktop
 * appeared, force-stopped every third-party package that had a process. Both are gone: the first changed a system wide
 * setting for a window that can keep itself full screen, and the second could take this app down with everything else the
 * instant Windows came on screen. Nothing here starts anything; it only puts the phone back.
 */
final class Root {
    private static boolean undone;

    private Root() {}

    /**
     * Removes this package's entry from {@code policy_control} when an earlier build put it there, once and off the main
     * thread. A setting that other tools wrote is only stripped of that one entry.
     */
    static void undoPolicy(final Context ctx) {
        if (undone || ctx == null) return;
        undone = true;
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            String cur = run("settings get global policy_control", 10);
            if (cur == null) return;
            cur = cur.trim();
            if (cur.isEmpty() || cur.equals("null") || !cur.contains(app.getPackageName())) return;
            StringBuilder rest = new StringBuilder();
            for (String part : cur.split(":")) {
                String one = part.trim();
                if (one.isEmpty() || one.contains(app.getPackageName())) continue;
                if (rest.length() > 0) rest.append(':');
                rest.append(one);
            }
            if (rest.toString().contains("'")) return;  // never hand a quote to the shell
            if (rest.length() == 0) run("settings delete global policy_control", 10);
            else run("settings put global policy_control '" + rest + "'", 10);
        }, "pocketnt-undo-policy").start();
    }

    /** Runs a script through {@code su} and returns its stdout, or null when there is no superuser or it fails. */
    private static String run(String script, int seconds) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[] {"su"});
            OutputStream in = p.getOutputStream();
            in.write(script.getBytes());
            in.flush();
            in.close();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = p.getInputStream().read(buf)) > 0) out.write(buf, 0, n);
            if (!p.waitFor(seconds, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            return p.exitValue() == 0 ? out.toString() : null;
        } catch (Exception e) {
            if (p != null) p.destroyForcibly();
            return null;
        }
    }
}
