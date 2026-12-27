package com.bhargava.streakly;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Set;

/** Keeps a phone alarm set for every habit reminder, so reminders ring even when the app is closed. */
public class ReminderScheduler {

    static final String PREFS = "streakly_reminders";
    static final String KEY_LIST = "list";
    static final String KEY_CODES = "codes";
    static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    static void save(Context c, String json) {
        prefs(c).edit().putString(KEY_LIST, json == null ? "[]" : json).apply();
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static JSONArray load(Context c) {
        try {
            return new JSONArray(prefs(c).getString(KEY_LIST, "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    static synchronized void scheduleAll(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        // Cancel the alarms we set last time.
        Set<String> old = prefs(c).getStringSet(KEY_CODES, new HashSet<>());
        for (String code : old) {
            try {
                am.cancel(pending(c, Integer.parseInt(code), null, null, null));
            } catch (Exception ignored) {}
        }

        Set<String> codes = new HashSet<>();
        JSONArray list = load(c);
        long now = System.currentTimeMillis();
        for (int i = 0; i < list.length(); i++) {
            try {
                JSONObject o = list.getJSONObject(i);
                long when = nextTrigger(o, now);
                if (when <= 0) continue;
                String id = o.getString("id");
                int code = id.hashCode();
                PendingIntent pi = pending(c, code, id, o.optString("title", "Habit"), o.optString("sound", "default"));
                setAlarm(c, am, when, pi);
                codes.add(String.valueOf(code));
            } catch (Exception ignored) {}
        }
        prefs(c).edit().putStringSet(KEY_CODES, codes).apply();
    }

    /**
     * Sets the alarm the same way a clock app does, so it fires on time even when the
     * screen is off and the phone is in battery-saving sleep.
     */
    static void setAlarm(Context c, AlarmManager am, long when, PendingIntent pi) {
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
            return;
        }
        PendingIntent show = PendingIntent.getActivity(c, 7004, new Intent(c, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.setAlarmClock(new AlarmManager.AlarmClockInfo(when, show), pi);
    }

    static PendingIntent pending(Context c, int code, String id, String title, String sound) {
        Intent i = new Intent(c, ReminderReceiver.class);
        i.setAction("com.bhargava.streakly.REMINDER." + code);
        if (id != null) i.putExtra("id", id);
        if (title != null) i.putExtra("title", title);
        if (sound != null) i.putExtra("sound", sound);
        return PendingIntent.getBroadcast(c, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Next moment (in India time) this habit's reminder should ring, or -1 if never. */
    static long nextTrigger(JSONObject o, long nowMillis) throws Exception {
        String[] hm = o.getString("time").split(":");
        int h = Integer.parseInt(hm[0]);
        int m = Integer.parseInt(hm[1]);
        JSONArray days = o.optJSONArray("days");
        Set<Integer> daySet = new HashSet<>();
        if (days != null) for (int i = 0; i < days.length(); i++) daySet.add(days.getInt(i));
        if (daySet.isEmpty()) return -1;
        LocalDate start = null;
        String sd = o.optString("startDate", "");
        if (sd != null && sd.length() >= 10) {
            try { start = LocalDate.parse(sd.substring(0, 10)); } catch (Exception ignored) {}
        }
        LocalDate today = ZonedDateTime.now(IST).toLocalDate();
        for (int d = 0; d <= 8; d++) {
            LocalDate date = today.plusDays(d);
            if (start != null && date.isBefore(start)) continue;
            int dow = date.getDayOfWeek().getValue() % 7; // Sunday = 0 ... Saturday = 6
            if (!daySet.contains(dow)) continue;
            long t = date.atTime(h, m).atZone(IST).toInstant().toEpochMilli();
            if (t > nowMillis + 1000) return t;
        }
        return -1;
    }

    /** Ring this habit again in a few minutes (Snooze button). */
    static void scheduleSnooze(Context c, String id, String title, String sound, int minutes) {
        ringAfter(c, id, title, sound, minutes * 60_000L, 1);
    }

    /** Ring once after a delay (used by Snooze and by the screen-off test). */
    static void ringAfter(Context c, String id, String title, String sound, long delayMs, int ring) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null || id == null) return;
        long when = System.currentTimeMillis() + delayMs;
        Intent i = new Intent(c, ReminderReceiver.class);
        i.setAction("com.bhargava.streakly.SNOOZE." + id.hashCode());
        i.putExtra("id", id);
        i.putExtra("title", title);
        i.putExtra("sound", sound == null ? "default" : sound);
        i.putExtra("ring", ring);
        PendingIntent pi = PendingIntent.getBroadcast(c, id.hashCode() ^ 0x5A5A5A, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            setAlarm(c, am, when, pi);
        } catch (Exception ignored) {}
    }

    /** True if the website told us this habit is already done today. */
    static boolean isDoneToday(Context c, String id) {
        String today = ZonedDateTime.now(IST).toLocalDate().toString();
        JSONArray list = load(c);
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o != null && id.equals(o.optString("id")) && today.equals(o.optString("doneDate", ""))) return true;
        }
        return false;
    }
}
