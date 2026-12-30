package com.bhargava.streakly;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * In-app update: reads app/latest.json, downloads the APK with Android's DownloadManager,
 * checks it, and hands it to Android's installer. No browser is involved.
 * All fields are only touched on the main thread.
 */
public class Updater {

    /** Where latest.json and the APK live. Updated by the GitHub build itself. */
    private static final String UPDATE_BASE = "https://raw.githubusercontent.com/Bhr033/Streakly/main/web/";
    private static final String PREFS = "streakly_update";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static Activity screen;          // only set while the app is on screen
    private static boolean checking;         // latest.json is being read
    private static boolean preparing;        // the APK is being handed to the installer
    private static boolean awaitingPermission;
    private static boolean hidden;           // the person closed the progress box
    private static AlertDialog progressDialog;
    private static ProgressBar bar;
    private static TextView label;
    static Intent pendingConfirm;            // installer screen waiting for the app to come back

    /** Check in the background. manual = true shows a message even when nothing is new. */
    static void check(final Activity a, final boolean manual) {
        MAIN.post(() -> {
            if (preparing) { toast(a, "The update is already being prepared"); return; }
            if (prefs(a).getLong("id", -1) != -1 && manual) { retry(a); return; }
            if (checking) return;
            checking = true;
            final Context app = a.getApplicationContext();
            new Thread(() -> {
                try {
                    URL base = new URL(UPDATE_BASE);
                    JSONObject j = new JSONObject(readText(new URL(base, "app/latest.json?t=" + System.currentTimeMillis())));
                    final long latest = j.getLong("versionCode");
                    final String name = j.optString("versionName", "");
                    final URL apk = new URL(base, j.optString("apk", "app/Streakly.apk"));
                    MAIN.post(() -> {
                        checking = false;
                        if (latest > installedCode(app)) {
                            if (prefs(app).getLong("id", -1) == -1) offer(a, latest, name, apk);
                        } else if (manual) {
                            toast(app, "Streakly is up to date ✔");
                        }
                    });
                } catch (Exception e) {
                    MAIN.post(() -> {
                        checking = false;
                        if (manual) toast(app, "Couldn't check for updates. Check your internet.");
                    });
                }
            }).start();
        });
    }

    /** Call from the activity's onResume. */
    static void resume(Activity a) {
        screen = a;
        SharedPreferences p = prefs(a);
        if (p.getLong("id", -1) != -1 && p.getLong("code", 0) <= installedCode(a)) {
            cleanUp(a); // already installed: remove the old download
            return;
        }
        if (pendingConfirm != null) {
            Intent confirm = pendingConfirm;
            pendingConfirm = null;
            showInstaller(a, confirm);
            return;
        }
        if (awaitingPermission) {
            awaitingPermission = false;
            if (canInstall(a)) install(a);
            else toast(a, "Updates need \"Allow from this source\". Tap Check for updates to try again.");
            return;
        }
        watch();
    }

    /** Call from the activity's onPause. The download carries on without the app. */
    static void pause() {
        MAIN.removeCallbacks(POLL);
        closeProgress();
        screen = null;
    }

    private static void offer(Activity a, long code, String name, URL apk) {
        if (a.isFinishing() || a.isDestroyed()) return;
        new AlertDialog.Builder(a)
                .setTitle("Update available")
                .setMessage("A newer Streakly" + (name.isEmpty() ? "" : " (" + name + ")")
                        + " is ready. Your habits stay as they are.")
                .setPositiveButton("Update", (d, w) -> startDownload(a, code, apk))
                .setNegativeButton("Later", null)
                .show();
    }

    private static void startDownload(Activity a, long code, URL apk) {
        if (prefs(a).getLong("id", -1) != -1) return; // one download at a time
        try {
            if (!"https".equals(apk.getProtocol())) throw new SecurityException("not https");
            File dir = a.getExternalFilesDir("updates");
            if (dir == null) { fail(a, "Phone storage isn't available right now."); return; }
            if (dir.getUsableSpace() < 50L * 1024 * 1024) {
                fail(a, "Not enough free storage. Free up at least 50 MB and try again.");
                return;
            }
            File file = apkFile(a, code);
            if (file.exists() && !file.delete()) { fail(a, "Couldn't replace the old download."); return; }
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(apk + "?v=" + code))
                    .setTitle("Streakly update")
                    .setMimeType("application/vnd.android.package-archive")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                    .setDestinationInExternalFilesDir(a, "updates", file.getName());
            long id = a.getSystemService(DownloadManager.class).enqueue(r);
            prefs(a).edit().putLong("id", id).putLong("code", code)
                    .putString("apk", apk.toString()).putBoolean("tried", false).apply();
            hidden = false;
            watch();
        } catch (Exception e) {
            fail(a, "Couldn't start the download. Check that Download Manager is enabled on your phone.");
        }
    }

    /** "Check for updates" while a download already exists. */
    private static void retry(Activity a) {
        hidden = false;
        prefs(a).edit().putBoolean("tried", false).apply();
        watch();
    }

    private static void watch() {
        MAIN.removeCallbacks(POLL);
        MAIN.post(POLL);
    }

    private static final Runnable POLL = new Runnable() {
        @Override
        public void run() {
            Activity a = screen;
            if (a == null || a.isFinishing()) return;
            long id = prefs(a).getLong("id", -1);
            if (id == -1) return;
            int status, reason;
            long done, total;
            DownloadManager dm = a.getSystemService(DownloadManager.class);
            try (Cursor c = dm.query(new DownloadManager.Query().setFilterById(id))) {
                if (c == null || !c.moveToFirst()) {
                    cleanUp(a);
                    fail(a, "The download was cancelled.");
                    return;
                }
                status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON));
                done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
            } catch (Exception e) {
                fail(a, "Couldn't read the download progress. Tap Check for updates to try again.");
                return;
            }
            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                closeProgress();
                if (!prefs(a).getBoolean("tried", false)) install(a);
                return;
            }
            if (status == DownloadManager.STATUS_FAILED) {
                cleanUp(a);
                fail(a, reason == DownloadManager.ERROR_INSUFFICIENT_SPACE
                        ? "Not enough free storage for the update."
                        : "The download failed (code " + reason + "). Check your internet and try again.");
                return;
            }
            if (!hidden) {
                int percent = total > 0 ? (int) (done * 100 / total) : -1;
                String text = status == DownloadManager.STATUS_PAUSED
                        ? "Waiting for the network… the download will resume"
                        : "Downloading…";
                showProgress(a, percent, percent < 0 ? text : text + " " + percent + "%");
            }
            MAIN.postDelayed(this, 500);
        }
    };

    private static void showProgress(Activity a, int percent, String text) {
        if (progressDialog == null) {
            int pad = (int) (24 * a.getResources().getDisplayMetrics().density);
            LinearLayout box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(pad, pad / 2, pad, 0);
            label = new TextView(a);
            bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);
            box.addView(label);
            box.addView(bar);
            progressDialog = new AlertDialog.Builder(a)
                    .setTitle("Updating Streakly")
                    .setView(box)
                    .setCancelable(false)
                    .setPositiveButton("Hide", (d, w) -> { hidden = true; closeProgress(); })
                    .setNegativeButton("Cancel", (d, w) -> {
                        cleanUp(a);
                        closeProgress();
                    })
                    .show();
        }
        bar.setIndeterminate(percent < 0);
        if (percent >= 0) bar.setProgress(percent);
        label.setText(text);
    }

    private static void closeProgress() {
        if (progressDialog != null) {
            try { progressDialog.dismiss(); } catch (Exception ignored) {}
        }
        progressDialog = null;
        bar = null;
        label = null;
    }

    private static boolean canInstall(Context c) {
        return c.getPackageManager().canRequestPackageInstalls();
    }

    private static void install(Activity a) {
        if (preparing) return;
        if (!canInstall(a)) {
            prefs(a).edit().putBoolean("tried", true).apply();
            new AlertDialog.Builder(a)
                    .setTitle("Allow Streakly to install updates")
                    .setMessage("On the next screen, turn on \"Allow from this source\", then press back.")
                    .setPositiveButton("Open settings", (d, w) -> {
                        try {
                            awaitingPermission = true;
                            a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + a.getPackageName())));
                        } catch (Exception e) {
                            awaitingPermission = false;
                            fail(a, "Couldn't open settings. Allow Streakly under \"Install unknown apps\".");
                        }
                    })
                    .setNegativeButton("Later", null)
                    .show();
            return;
        }
        preparing = true;
        prefs(a).edit().putBoolean("tried", true).apply();
        final Context app = a.getApplicationContext();
        final File file = apkFile(app, prefs(app).getLong("code", 0));
        toast(app, "Preparing the installer…");
        new Thread(() -> {
            String error = verify(app, file);
            if (error == null) error = commit(app, file);
            final String result = error;
            MAIN.post(() -> {
                preparing = false;
                if (result != null) {
                    cleanUp(app);
                    if (screen != null) fail(screen, result);
                    else toast(app, result);
                }
            });
        }).start();
    }

    /** null = the file is a newer Streakly this phone can run, otherwise the reason it isn't. */
    @SuppressWarnings("deprecation")
    private static String verify(Context c, File file) {
        if (!file.isFile()) return "The downloaded file is missing. Please try again.";
        PackageInfo p = c.getPackageManager().getPackageArchiveInfo(file.getPath(), 0);
        if (p == null) return "The downloaded file is damaged or not supported. Please try again.";
        if (!c.getPackageName().equals(p.packageName)) return "The downloaded file isn't Streakly.";
        long code = Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
        if (code <= installedCode(c)) return "The new version isn't ready yet. Try again in a few minutes.";
        if (p.applicationInfo != null && p.applicationInfo.minSdkVersion > Build.VERSION.SDK_INT) {
            return "This update needs a newer version of Android.";
        }
        return null;
    }

    /** Hands the APK to Android, which asks the person to confirm. null = handed over. */
    private static String commit(Context c, File file) {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        int id = -1;
        try {
            for (PackageInstaller.SessionInfo old : pi.getMySessions()) {
                try { pi.abandonSession(old.getSessionId()); } catch (Exception ignored) {}
            }
            PackageInstaller.SessionParams sp =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setAppPackageName(c.getPackageName());
            sp.setSize(file.length());
            if (Build.VERSION.SDK_INT >= 31) {
                sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
            }
            id = pi.createSession(sp);
            try (PackageInstaller.Session s = pi.openSession(id)) {
                try (InputStream in = new FileInputStream(file);
                     OutputStream out = s.openWrite("streakly", 0, file.length())) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    s.fsync(out);
                }
                int flags = PendingIntent.FLAG_UPDATE_CURRENT
                        | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                s.commit(PendingIntent.getBroadcast(c, id,
                        new Intent(c, InstallResultReceiver.class), flags).getIntentSender());
            }
            return null;
        } catch (Exception e) {
            if (id != -1) {
                try { pi.abandonSession(id); } catch (Exception ignored) {}
            }
            return "Couldn't prepare the installation. Check your free storage and try again.";
        }
    }

    static void showInstaller(Context c, Intent confirm) {
        try {
            c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            toast(c, "Couldn't open Android's installer.");
        }
    }

    private static File apkFile(Context c, long code) {
        return new File(c.getExternalFilesDir("updates"), "streakly-" + code + ".apk");
    }

    /** Forgets the download and deletes its file. */
    private static void cleanUp(Context c) {
        long id = prefs(c).getLong("id", -1);
        if (id != -1) {
            try { c.getSystemService(DownloadManager.class).remove(id); } catch (Exception ignored) {}
        }
        prefs(c).edit().clear().apply();
    }

    private static void fail(Activity a, String message) {
        closeProgress();
        if (a.isFinishing() || a.isDestroyed()) return;
        new AlertDialog.Builder(a)
                .setTitle("Update didn't finish")
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @SuppressWarnings("deprecation")
    private static long installedCode(Context c) {
        try {
            PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
        } catch (Exception e) {
            return Long.MAX_VALUE; // can't tell — don't nag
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
        } finally {
            con.disconnect();
        }
    }

    private static void toast(Context c, String msg) {
        Toast.makeText(c.getApplicationContext(), msg, Toast.LENGTH_LONG).show();
    }
}
