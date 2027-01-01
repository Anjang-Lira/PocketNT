package com.pocketnt.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a rooted phone lets this app do beyond the ordinary APIs:
 * <ul>
 *   <li>force Android's bars away for this package through the system's own immersive policy;</li>
 *   <li>stop third-party apps that are still running while Windows is, so the memory and CPU are ours.</li>
 * </ul>
 * Every call is off the main thread and does nothing at all when there is no superuser.
 */
final class Root {
    private static final Pattern STOPPED = Pattern.compile("STOPPED=(\\d+)");

    private static Boolean rooted;
    private static boolean immersiveTried, cleaned;

    private Root() {}

    // ---- superuser ----

    /** Whether {@code su} answers as uid 0. Blocking; call from a worker thread. */
    private static boolean isRoot() {
        Boolean cached = rooted;
        if (cached != null) return cached;
        synchronized (Root.class) {
            if (rooted == null) {
                String out = run("id", 10);
                rooted = out != null && out.contains("uid=0");
            }
            return rooted;
        }
    }

    /** Runs a script through {@code su} and returns its stdout, or null when there is no root or it fails. */
    private static String run(String script, int seconds) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su"});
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
            if (p.exitValue() != 0) return null;
            return out.toString();
        } catch (Exception e) {
            if (p != null) p.destroyForcibly();
            return null;
        }
    }

    // ---- the bars, enforced by the system ----

    /**
     * Adds this package to Android's global immersive policy. The in-app insets hiding already does this; the policy
     * is the system doing it itself, so a swipe can only bring the bars for a moment even if an in-app callback is lost.
     * An existing policy_control is left alone rather than overwritten.
     */
    static void enforceImmersive(final Context ctx) {
        if (immersiveTried || ctx == null) return;
        immersiveTried = true;
        final String pkg = ctx.getPackageName();
        new Thread(() -> {
            if (!isRoot()) return;
            String cur = run("settings get global policy_control", 10);
            if (cur == null) return;
            cur = cur.trim();
            if (cur.contains(pkg)) return;
            if (!cur.isEmpty() && !cur.equals("null")) return;  // the user or another tool set a policy: do not replace it
            run("settings put global policy_control immersive.full=" + pkg, 10);
        }, "pocketnt-root-bars").start();
    }

    // ---- background apps ----

    /**
     * Force-stops third-party apps that have a process while Windows is up, except the launcher, the input methods,
     * accessibility services and this app itself. Force-stop also clears their alarms and jobs until they are opened
     * again, which is the aggressive "freezer" behaviour asked for. Apps with no process are left untouched: there is
     * no memory to reclaim and stopping them would only delay their notifications.
     */
    static void cleanBackground(final Context ctx) {
        if (cleaned || ctx == null) return;
        cleaned = true;
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            if (!isRoot()) return;
            final Set<String> keep = keepPackages(app);
            final List<String> targets = new ArrayList<>();
            PackageManager pm = app.getPackageManager();
            for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                String pkg = ai.packageName;
                if (pkg == null || !pkg.matches("[A-Za-z0-9_.]+")) continue;
                if (pkg.equals(app.getPackageName()) || keep.contains(pkg)) continue;
                targets.add(pkg);
            }
            if (targets.isEmpty()) return;

            StringBuilder script = new StringBuilder("n=0\nfor p in");
            for (String p : targets) script.append(' ').append(p);
            script.append("; do\n")
                  .append("  if pidof \"$p\" >/dev/null 2>&1; then\n")
                  .append("    am force-stop \"$p\" >/dev/null 2>&1 && n=$((n+1))\n")
                  .append("  fi\n")
                  .append("done\necho STOPPED=$n\n");
            String out = run(script.toString(), 60);
            if (out == null) return;
            Matcher m = STOPPED.matcher(out);
            if (!m.find()) return;
            final int count = Integer.parseInt(m.group(1));
            if (count <= 0) return;
            new Handler(Looper.getMainLooper()).post(() -> {
                try {
                    Toast.makeText(app, app.getString(R.string.root_clean_toast, count), Toast.LENGTH_SHORT).show();
                } catch (Exception ignored) {
                    // the activity may be gone; the stopping itself already happened
                }
            });
        }, "pocketnt-root-clean").start();
    }

    /** Packages the system has to keep alive while the phone is being used as a computer. */
    private static Set<String> keepPackages(Context ctx) {
        Set<String> keep = new HashSet<>();
        PackageManager pm = ctx.getPackageManager();

        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo ri : pm.queryIntentActivities(home, 0)) {
            if (ri.activityInfo != null && ri.activityInfo.packageName != null) keep.add(ri.activityInfo.packageName);
        }
        addComponents(keep, Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD));
        addComponents(keep, Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ENABLED_INPUT_METHODS));
        addComponents(keep, Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES));
        return keep;
    }

    /** A secure setting may list one component ({@code pkg/cls}) or several separated by {@code :}; keep each package. */
    private static void addComponents(Set<String> out, String value) {
        if (value == null) return;
        for (String part : value.split("[:;]")) {
            int slash = part.indexOf('/');
            String pkg = slash > 0 ? part.substring(0, slash) : part.trim();
            if (!pkg.isEmpty()) out.add(pkg);
        }
    }
}
