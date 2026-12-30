package com.bhargava.streakly;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * "Update available" for the Streakly app itself.
 * Every GitHub build publishes the new APK and a small file (app/latest.json) on the website.
 * The app reads that file, and if the version is newer it offers to open the download in the browser.
 */
public class Updater {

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
                if (latest > installedCode(a)) {
                    final URL apkUrl = new URL("https://github.com/Bhr033/Streakly/releases/latest/download/Streakly.apk");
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
        if (a.isFinishing()) return;
        new AlertDialog.Builder(a)
                .setTitle("Update available")
                .setMessage("A newer Streakly" + (versionName.isEmpty() ? "" : " (" + versionName + ")")
                        + " is ready. Download it and tap the file to install. Your habits stay as they are.")
                .setPositiveButton("Download update", (d, w) -> download(a, apkUrl))
                .setNegativeButton("Later", null)
                .show();
    }

    /**
     * Opens the download in the phone's browser; you then tap the file to install it.
     * The app does not install anything by itself (Google Play Protect treats that as risky).
     */
    private static void download(final Activity a, final URL apkUrl) {
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl.toString())));
            toast(a, "When the download finishes, tap the file to install it");
        } catch (Exception e) {
            toast(a, "Couldn't open the browser. Please try again.");
        }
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
