package com.bhargava.streakly;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Every 1.5 hours (between 8 AM and 10 PM India time) shows a notification
 * naming the habit that is still not done today. Stays quiet when everything is done.
 * Re-arms itself each time, so it keeps going even when the app is closed.
 */
public class NagReceiver extends BroadcastReceiver {

    static final String CHANNEL = "habit_nudges";
    static final String ACTION = "com.bhargava.streakly.NAG";
    static final long INTERVAL_MS = 90L * 60L * 1000L; // 1.5 hours
    static final int START_HOUR = 8;   // no nudges before 8 AM
    static final int END_HOUR = 22;    // ...or after 10 PM
    static final int NOTIF_ID = 7100;

    private static PendingIntent pending(Context c, int flags) {
        Intent i = new Intent(c, NagReceiver.class).setAction(ACTION);
        return PendingIntent.getBroadcast(c, 7100, i, flags | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Start the 1.5-hour cycle if it is not already running. */
    static void ensureScheduled(Context c) {
        if (pending(c, PendingIntent.FLAG_NO_CREATE) != null) return;
        scheduleNext(c);
    }

    static void scheduleNext(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            PendingIntent pi = pending(c, PendingIntent.FLAG_UPDATE_CURRENT);
            long when = System.currentTimeMillis() + INTERVAL_MS;
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
            }
        } catch (Exception ignored) {}
    }

    static void createChannel(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Habit nudges", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("Every 1.5 hours: a reminder about habits you have not done yet today");
        nm.createNotificationChannel(ch);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        try {
            int hour = ZonedDateTime.now(WidgetLogic.IST).getHour();
            if (hour >= START_HOUR && hour < END_HOUR && !MainActivity.inForeground) {
                notifyIfPending(c, false);
            }
        } catch (Exception ignored) {
        } finally {
            scheduleNext(c);
        }
    }

    /** "Test check notification" button: always shows one, using a real pending habit when there is one. */
    static void sendTest(Context c) {
        new NagReceiver().notifyIfPending(c, true);
    }

    private void notifyIfPending(Context c, boolean test) {
        WidgetStore.Snapshot snap = WidgetStore.load(c);
        if (!snap.hasData && !test) return; // not signed in yet
        List<WidgetLogic.Habit> left = new ArrayList<>();
        for (WidgetLogic.Habit h : WidgetLogic.dueOn(snap.habits, WidgetLogic.today())) {
            if (!WidgetLogic.isDone(h, WidgetLogic.today())) left.add(h);
        }
        if (left.isEmpty() && !test) return;

        String title;
        String text;
        if (left.isEmpty()) {
            title = "Test: habit check";
            text = "This is how your 1.5-hour reminder looks. Right now every habit is done! 🔥";
        } else {
        WidgetLogic.Habit first = left.get(0);
        String name = (first.emoji.isEmpty() ? "" : first.emoji + " ") + first.name;
        if (left.size() == 1) {
            title = "One habit left today";
            text = name + " is not done yet. Finish it to keep your streak! 🔥";
        } else {
            title = left.size() + " habits left today";
            text = name + " and " + (left.size() - 1) + " more are not done yet. 🔥";
        }
        if (test) title = "Test: " + title;
        }

        createChannel(c);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(0xFF7C5CFF)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(WidgetStore.openAppIntent(c))
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .build();
        nm.notify(NOTIF_ID, n);
    }
}
