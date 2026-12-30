package com.bhargava.streakly;

import android.Manifest;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Streakly app = a window that shows the Streakly website.
 * Because the app loads the website, every website update reaches the app
 * automatically — no new APK needed.
 */
public class MainActivity extends Activity {

    static volatile boolean inForeground = false;

    private static final int FILE_REQUEST = 1001;
    private WebView web;
    private ValueCallback<Uri[]> fileCallback;
    private String siteUrl;
    private String siteHost;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        siteUrl = getString(R.string.site_url);
        siteHost = Uri.parse(siteUrl).getHost();

        ReminderReceiver.createChannel(this);
        AlarmService.createChannel(this);

        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#0a0a0f"));
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setUserAgentString(s.getUserAgentString() + " StreaklyAndroid");

        web.addJavascriptInterface(new Bridge(), "StreaklyAndroid");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                String host = u.getHost();
                if (host != null && host.equals(siteHost)) return false; // stay inside the app
                if ("file".equals(u.getScheme())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) {}
                return true; // other links open in the normal browser
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    view.loadUrl("file:///android_asset/offline.html");
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try {
                    startActivityForResult(Intent.createChooser(i, "Choose your Streakly backup (.json)"), FILE_REQUEST);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState);
        } else {
            web.loadUrl(siteUrl);
        }

        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        }

        ReminderScheduler.scheduleAll(this);
        NagReceiver.ensureScheduled(this); // 1.5-hour nudges for habits not done yet
        askFullScreenPermissionOnce();
        Updater.check(this, false); // offers an update if a newer app is available
    }

    /** Android 14+: the alarm screen needs "full screen notifications" allowed. Ask once. */
    private void askFullScreenPermissionOnce() {
        if (Build.VERSION.SDK_INT < 34) return;
        try {
            android.app.NotificationManager nm = getSystemService(android.app.NotificationManager.class);
            if (nm == null || nm.canUseFullScreenIntent()) return;
            android.content.SharedPreferences p = getSharedPreferences("streakly_app", MODE_PRIVATE);
            if (p.getBoolean("asked_fullscreen", false)) return;
            p.edit().putBoolean("asked_fullscreen", true).apply();
            Toast.makeText(this, "Turn ON this switch so habit alarms can show full screen", Toast.LENGTH_LONG).show();
            Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception ignored) {}
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_REQUEST) {
            if (fileCallback != null) {
                fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
                fileCallback = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onBackPressed() {
        // 1) close an open pop-up, 2) from any other page go to the Dashboard,
        // 3) already on the Dashboard -> send the app to the phone's home screen.
        web.evaluateJavascript(
                "(typeof handleAndroidBack==='function')?handleAndroidBack():'exit'",
                value -> {
                    if (value != null && (value.contains("closed") || value.contains("dashboard"))) return;
                    moveTaskToBack(true);
                });
    }

    @Override
    protected void onResume() {
        super.onResume();
        inForeground = true;
        web.onResume();
        // Pick up anything tapped on the home-screen widget while the app was closed.
        web.evaluateJavascript("if(typeof syncNativeWidgets==='function')syncNativeWidgets();", null);
        web.evaluateJavascript("if(typeof syncSteps==='function')syncSteps(true);", null);
    }

    @Override
    protected void onPause() {
        inForeground = false;
        SoundPlayer.stopPreview();
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        web.saveState(outState);
    }

    /** Functions the website can call when it is running inside this app. */
    private class Bridge {

        @JavascriptInterface
        public void saveFile(String fileName, String content) {
            boolean ok = false;
            String where = "";
            try {
                byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                    v.put(MediaStore.MediaColumns.MIME_TYPE, "application/json");
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Streakly");
                    ContentResolver r = getContentResolver();
                    Uri uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (uri != null) {
                        try (OutputStream os = r.openOutputStream(uri)) {
                            if (os != null) { os.write(bytes); ok = true; }
                        }
                    }
                    where = "Downloads/Streakly/" + fileName;
                } else {
                    File dir = getExternalFilesDir(null);
                    File f = new File(dir, fileName);
                    try (FileOutputStream os = new FileOutputStream(f)) { os.write(bytes); ok = true; }
                    where = f.getAbsolutePath();
                }
            } catch (Exception e) {
                ok = false;
            }
            final String msg = ok ? "Backup saved: " + where : "Couldn't save the backup file";
            runOnUiThread(() -> Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show());
        }

        @JavascriptInterface
        public void toast(String message) {
            runOnUiThread(() -> Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show());
        }

        @JavascriptInterface
        public String stepsStatus() {
            return StepSync.status(MainActivity.this);
        }

        @JavascriptInterface
        public void connectSteps() {
            runOnUiThread(() -> StepSync.connect(MainActivity.this));
        }

        @JavascriptInterface
        public void readSteps(String datesJson) {
            runOnUiThread(() -> StepSync.read(MainActivity.this, web, datesJson));
        }

        @JavascriptInterface
        public void setReminders(String json) {
            ReminderScheduler.save(MainActivity.this, json);
            ReminderScheduler.scheduleAll(MainActivity.this);
        }

        /** The website sends today's habits here so the home-screen widgets can show them. */
        @JavascriptInterface
        public void setWidgetData(String json) {
            WidgetStore.saveData(MainActivity.this, json);
            WidgetStore.refreshAll(MainActivity.this);
        }

        /** The website collects "Done" taps made on the widget (JSON array) and saves them to the cloud. */
        @JavascriptInterface
        public String takeWidgetActions() {
            return WidgetStore.takePending(MainActivity.this);
        }

        /** Tells the website that the phone rings the alarms, so it doesn't show its own pop-up too. */
        @JavascriptInterface
        public boolean hasNativeAlarm() {
            return true;
        }

        /** "Test alarm" button on the Account page. */
        @JavascriptInterface
        public void testAlarm() {
            try {
                AlarmService.start(MainActivity.this, "test", "🔥 Test alarm", "default", 1);
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "Couldn't start the alarm", Toast.LENGTH_LONG).show());
            }
        }

        /** "Test check notification" button on the Account page. */
        @JavascriptInterface
        public void testNudge() {
            try {
                android.app.NotificationManager nm = getSystemService(android.app.NotificationManager.class);
                if (nm != null && !nm.areNotificationsEnabled()) {
                    runOnUiThread(() -> Toast.makeText(MainActivity.this,
                            "Notifications are turned off for Streakly. Turn them on in phone Settings.", Toast.LENGTH_LONG).show());
                    return;
                }
                NagReceiver.sendTest(MainActivity.this);
                runOnUiThread(() -> Toast.makeText(MainActivity.this,
                        "Test notification sent. Pull down your notification bar.", Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "Couldn't send the test notification", Toast.LENGTH_LONG).show());
            }
        }

        /** Rings in 10 seconds, so you can lock the phone and check the screen-off alarm. */
        @JavascriptInterface
        public void testAlarmLater() {
            ReminderScheduler.ringAfter(MainActivity.this, "test", "🔥 Screen-off test", "default", 10_000L, 1);
            runOnUiThread(() -> Toast.makeText(MainActivity.this,
                    "Now press the power button. The alarm rings in 10 seconds.", Toast.LENGTH_LONG).show());
        }

        /** Opens whichever phone setting is still blocking the screen-off alarm. */
        @JavascriptInterface
        public void alarmSettings() {
            runOnUiThread(() -> {
                try {
                    android.app.NotificationManager nm = getSystemService(android.app.NotificationManager.class);
                    if (nm != null && !nm.areNotificationsEnabled()) {
                        Toast.makeText(MainActivity.this, "Turn ON notifications for Streakly", Toast.LENGTH_LONG).show();
                        startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName()));
                    } else if (Build.VERSION.SDK_INT >= 34 && nm != null && !nm.canUseFullScreenIntent()) {
                        Toast.makeText(MainActivity.this, "Turn ON this switch", Toast.LENGTH_LONG).show();
                        startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                Uri.parse("package:" + getPackageName())));
                    } else {
                        Toast.makeText(MainActivity.this,
                                "Main permissions are ON. If it still fails, allow \"Show on lock screen\" and unrestricted battery here.",
                                Toast.LENGTH_LONG).show();
                        startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + getPackageName())));
                    }
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Couldn't open phone settings", Toast.LENGTH_LONG).show();
                }
            });
        }

        /** Plays a few seconds of an alarm sound (used by the sound picker). */
        @JavascriptInterface
        public void previewSound(String key) {
            SoundPlayer.preview(MainActivity.this, key);
        }

        @JavascriptInterface
        public void stopPreview() {
            SoundPlayer.stopPreview();
        }

        /** "Check for updates" button on the Account page. */
        @JavascriptInterface
        public void checkForUpdate() {
            Updater.check(MainActivity.this, true);
        }

        @JavascriptInterface
        public void reload() {
            runOnUiThread(() -> web.loadUrl(siteUrl));
        }

        @JavascriptInterface
        public String appVersion() {
            try {
                return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            } catch (Exception e) {
                return "";
            }
        }
    }
}
