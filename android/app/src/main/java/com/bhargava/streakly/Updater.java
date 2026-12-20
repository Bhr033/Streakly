package com.bhargava.streakly;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * "Update available" for the Streakly app itself.
 * Every GitHub build publishes the new APK and a small file (app/latest.json) on the website.
 * The app reads that file, and if the version is newer it offers to download and install it.
 */
public class Updater {

    private static volatile boolean busy = false;

    /** Where the newest APK + latest.json live. Updated by the GitHub build itself, so it never goes stale
     *  (independent of whichever host shows the website). */
    private static final String UPDATE_BASE = "https://raw.githubusercontent.com/Bhr033/Streakly/main/web/";

    /** Check in the background. manual = true shows a message even when nothing is new. */
    static void check(final Activity a, final boolean manual) {
        new Thread(() -> {
            try {
                URL base = new URL(UPDATE_BASE);
                URL meta = new URL(base, "app/latest.json?t=" + System.currentTimeMillis());
                JSONObject j = new JSONObject(readText(meta));
                long latest = j.optLong("versionCode", 0);
                String name = j.optString("versionName", "");
                String apk = j.optString("apk", "app/Streakly.apk");
                if (latest > installedCode(a)) {
                    final URL apkUrl = new URL(base, apk);
                    final String label = name;
                    a.runOnUiThread(() -> offer(a, label, apkUrl));
                } else if (manual) {
                    toast(a, "Streakly is up to date ✔");
                }
            } catch (Exception e) {
                if (manual) toast(a, "Couldn't check for updates. Check your internet.");
            }
        }).start();
    }

    @SuppressWarnings("deprecation")
    private static long installedCode(Context c) {
        try {
            android.content.pm.PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
        } catch (Exception e) {
            return Long.MAX_VALUE; // can't tell — don't nag
        }
    }

    private static void offer(final Activity a, String versionName, final URL apkUrl) {
        if (a.isFinishing() || busy) return;
        new AlertDialog.Builder(a)
                .setTitle("Update available")
                .setMessage("A newer Streakly" + (versionName.isEmpty() ? "" : " (" + versionName + ")")
                        + " is ready. It takes a few seconds, and your habits stay as they are.")
                .setPositiveButton("Update now", (d, w) -> install(a, apkUrl))
                .setNegativeButton("Later", null)
                .show();
    }

    private static void install(final Activity a, final URL apkUrl) {
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(a, "Turn ON \"Allow from this source\", then press back and tap Update again",
                    Toast.LENGTH_LONG).show();
            try {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + a.getPackageName())));
            } catch (Exception ignored) {}
            return;
        }
        busy = true;
        toast(a, "Downloading the update…");
        new Thread(() -> {
            try {
                HttpURLConnection con = (HttpURLConnection) apkUrl.openConnection();
                con.setConnectTimeout(15000);
                con.setReadTimeout(30000);
                con.setUseCaches(false);
                long total = con.getContentLengthLong();
                PackageInstaller pi = a.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams sp =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                if (Build.VERSION.SDK_INT >= 31) {
                    sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                }
                int id = pi.createSession(sp);
                PackageInstaller.Session s = pi.openSession(id);
                try (InputStream in = con.getInputStream();
                     OutputStream out = s.openWrite("streakly", 0, total > 0 ? total : -1)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    s.fsync(out);
                }
                Intent cb = new Intent(a, InstallResultReceiver.class);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT
                        | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                PendingIntent pend = PendingIntent.getBroadcast(a, id, cb, flags);
                s.commit(pend.getIntentSender());
                s.close();
            } catch (Exception e) {
                toast(a, "Couldn't download the update. Try again in a moment.");
            } finally {
                busy = false;
            }
        }).start();
    }

    private static String readText(URL u) throws Exception {
        HttpURLConnection con = (HttpURLConnection) u.openConnection();
        con.setConnectTimeout(10000);
        con.setReadTimeout(10000);
        con.setUseCaches(false);
        try (InputStream in = con.getInputStream()) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static void toast(final Activity a, final String msg) {
        a.runOnUiThread(() -> Toast.makeText(a, msg, Toast.LENGTH_LONG).show());
    }
}
