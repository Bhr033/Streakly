package com.bhargava.streakly;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.os.Build;

/** Rings when a habit reminder time arrives. */
public class ReminderReceiver extends BroadcastReceiver {

    static final String CHANNEL = "habit_reminders";

    static void createChannel(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Habit reminders", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Reminders for your Streakly habits");
        ch.enableVibration(true);
        ch.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build());
        nm.createNotificationChannel(ch);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        String id = intent.getStringExtra("id");
        String title = intent.getStringExtra("title");
        String sound = intent.getStringExtra("sound");
        try {
            // Ring like a clock alarm, unless the habit is already done today.
            if (id != null && !ReminderScheduler.isDoneToday(c, id)) {
                String t = title == null ? "Habit" : title;
                try {
                    AlarmService.start(c, id, t, sound, intent.getIntExtra("ring", 1));
                } catch (Exception e) {
                    show(c, id, t); // the phone blocked the alarm — fall back to a normal notification
                }
            }
        } finally {
            ReminderScheduler.scheduleAll(c); // set up the next one
        }
    }

    private void show(Context c, String id, String title) {
        createChannel(c);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Intent open = new Intent(c, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(0xFF7C5CFF)
                .setContentTitle("Streakly · " + title)
                .setContentText("Time to check this off for today.")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .build();
        nm.notify(id.hashCode(), n);
    }
}
