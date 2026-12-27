package com.bhargava.streakly;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * Rings like a normal clock alarm: plays the phone's alarm tone on repeat,
 * vibrates, and shows the alarm screen with "Turn off" and "Snooze" buttons.
 * If nobody answers, it rings again every few minutes (see MAX_RINGS).
 */
public class AlarmService extends Service {

    static final String CHANNEL = "habit_alarms";
    static final int NOTIFICATION_ID = 4242;
    static final String ACTION_START = "com.bhargava.streakly.ALARM_START";
    static final String ACTION_STOP = "com.bhargava.streakly.ALARM_STOP";
    static final String ACTION_SNOOZE = "com.bhargava.streakly.ALARM_SNOOZE";
    static final int SNOOZE_MINUTES = 10;
    static final long AUTO_STOP_MS = 60 * 1000L;          // each ring lasts 1 minute
    static final long REPEAT_GAP_MS = 5 * 60 * 1000L;     // ignored? ring again 5 minutes later
    static final int MAX_RINGS = 5;                       // ...at most this many times in total

    static volatile boolean ringing = false;

    private MediaPlayer player;
    private Vibrator vibrator;
    private PowerManager.WakeLock wakeLock;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable autoStop = this::ringIgnored;
    private int curRing = 1;
    private String curId = "";
    private String curTitle = "Habit";
    private String curSound = "default";

    static void start(Context c, String id, String title, String sound, int ring) {
        Intent i = new Intent(c, AlarmService.class);
        i.setAction(ACTION_START);
        i.putExtra("id", id);
        i.putExtra("title", title);
        i.putExtra("sound", sound == null ? "default" : sound);
        i.putExtra("ring", ring);
        c.startForegroundService(i);
    }

    static void createChannel(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Habit alarms", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Alarm-style ringing for your Streakly habit reminders");
        ch.setSound(null, null);     // the alarm tone is played by this service
        ch.enableVibration(false);   // vibration is done by this service
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopAlarm();
            return START_NOT_STICKY;
        }
        if (ACTION_SNOOZE.equals(action)) {
            ReminderScheduler.scheduleSnooze(this, curId, curTitle, curSound, SNOOZE_MINUTES);
            stopAlarm();
            return START_NOT_STICKY;
        }

        String id = intent == null ? null : intent.getStringExtra("id");
        String title = intent == null ? null : intent.getStringExtra("title");
        curId = id == null ? "" : id;
        curTitle = title == null ? "Habit" : title;
        String snd = intent == null ? null : intent.getStringExtra("sound");
        curSound = snd == null ? "default" : snd;
        curRing = intent == null ? 1 : intent.getIntExtra("ring", 1);

        createChannel(this);
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIFICATION_ID, n);
        }
        ringing = true;
        startSound();
        startVibration();
        acquireWakeLock();
        wakeScreen();
        openAlarmScreen();
        handler.removeCallbacks(autoStop);
        handler.postDelayed(autoStop, AUTO_STOP_MS);
        return START_NOT_STICKY;
    }

    private PendingIntent screenIntent() {
        Intent i = new Intent(this, AlarmActivity.class);
        i.putExtra("id", curId);
        i.putExtra("title", curTitle);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION);
        return PendingIntent.getActivity(this, 7, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private PendingIntent serviceIntent(String action, int code) {
        Intent i = new Intent(this, AlarmService.class);
        i.setAction(action);
        return PendingIntent.getService(this, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification buildNotification() {
        PendingIntent screen = screenIntent();
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(0xFF7C5CFF)
                .setContentTitle("⏰ " + curTitle)
                .setContentText("Time for your habit")
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setContentIntent(screen)
                .setFullScreenIntent(screen, true)
                .addAction(new Notification.Action.Builder(null, "Turn off", serviceIntent(ACTION_STOP, 8)).build())
                .addAction(new Notification.Action.Builder(null, "Snooze " + SNOOZE_MINUTES + " min", serviceIntent(ACTION_SNOOZE, 9)).build())
                .build();
    }

    private void openAlarmScreen() {
        // Works straight away when the phone is unlocked and Streakly is allowed to;
        // otherwise the full-screen notification opens it.
        try {
            Intent i = new Intent(this, AlarmActivity.class);
            i.putExtra("id", curId);
            i.putExtra("title", curTitle);
            i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION);
            startActivity(i);
        } catch (Exception ignored) {}
    }

    private void startSound() {
        stopSound();
        SoundPlayer.stopPreview();
        Uri uri = SoundPlayer.uriFor(this, curSound);
        if (!playUri(uri) && !"default".equals(curSound)) {
            playUri(SoundPlayer.uriFor(this, "default")); // chosen sound failed — use the phone's alarm tone
        }
    }

    private boolean playUri(Uri uri) {
        if (uri == null) return false;
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            mp.setDataSource(this, uri);
            mp.setLooping(true);
            mp.prepare();
            mp.start();
            player = mp;
            return true;
        } catch (Exception e) {
            player = null;
            return false;
        }
    }

    private void stopSound() {
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
    }

    @SuppressWarnings("deprecation")
    private void startVibration() {
        try {
            vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (vibrator == null || !vibrator.hasVibrator()) return;
            AudioAttributes aa = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build();
            vibrator.vibrate(VibrationEffect.createWaveform(new long[]{0, 800, 800}, 0), aa);
        } catch (Exception ignored) {}
    }

    /** Switch the display on, in case the phone is sleeping. */
    @SuppressWarnings("deprecation")
    private void wakeScreen() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm == null || pm.isInteractive()) return;
            pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "Streakly:screen").acquire(15_000L);
        } catch (Exception ignored) {}
    }

    private void acquireWakeLock() {
        try {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Streakly:alarm");
            }
            if (!wakeLock.isHeld()) wakeLock.acquire(AUTO_STOP_MS + 60_000L);
        } catch (Exception ignored) {}
    }

    /** Nobody tapped Turn off or Snooze: go quiet, then come back a little later. */
    private void ringIgnored() {
        if (curRing < MAX_RINGS) {
            ReminderScheduler.ringAfter(this, curId, curTitle, curSound, REPEAT_GAP_MS, curRing + 1);
        }
        stopAlarm();
    }

    void stopAlarm() {
        handler.removeCallbacks(autoStop);
        ringing = false;
        stopSound();
        try { if (vibrator != null) vibrator.cancel(); } catch (Exception ignored) {}
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Exception ignored) {}
        AlarmActivity.closeIfOpen();
        try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Exception ignored) {}
        stopSelf();
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(autoStop);
        ringing = false;
        stopSound();
        try { if (vibrator != null) vibrator.cancel(); } catch (Exception ignored) {}
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
