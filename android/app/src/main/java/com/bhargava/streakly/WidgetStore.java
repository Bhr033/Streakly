package com.bhargava.streakly;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Holds the habit snapshot the website sends to the phone, and the "I tapped Done on the widget"
 * queue that the website picks up the next time the app opens.
 *
 *   website --setWidgetData(json)--> [data]  --> widgets draw from it
 *   widget tap --> [data] updated instantly + [pending] queue --> website applies it & saves to the cloud
 */
final class WidgetStore {

    static final String PREFS = "streakly_widget";
    static final String KEY_DATA = "data";
    static final String KEY_PENDING = "pending";

    static final String ACTION_TAP = "com.bhargava.streakly.WIDGET_TAP";
    static final String ACTION_REFRESH = "com.bhargava.streakly.WIDGET_REFRESH";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------ website -> phone

    static synchronized void saveData(Context c, String json) {
        SharedPreferences.Editor e = prefs(c).edit();
        if (json == null || json.trim().isEmpty()) {
            e.remove(KEY_DATA).remove(KEY_PENDING); // signed out
        } else {
            e.putString(KEY_DATA, json);
        }
        e.apply();
    }

    /** The website calls this to collect widget taps. Returns a JSON array and empties the queue. */
    static synchronized String takePending(Context c) {
        String s = prefs(c).getString(KEY_PENDING, "[]");
        prefs(c).edit().remove(KEY_PENDING).apply();
        return s == null ? "[]" : s;
    }

    // ------------------------------------------------------------ reading

    static final class Snapshot {
        boolean hasData;
        List<WidgetLogic.Habit> habits = new ArrayList<>();
    }

    static synchronized Snapshot load(Context c) {
        Snapshot snap = new Snapshot();
        String raw = prefs(c).getString(KEY_DATA, "");
        if (raw == null || raw.isEmpty()) return snap;
        try {
            JSONObject root = new JSONObject(raw);
            JSONArray hs = root.optJSONArray("habits");
            JSONObject logs = root.optJSONObject("logs");
            snap.hasData = true;
            if (hs == null) return snap;
            for (int i = 0; i < hs.length(); i++) {
                JSONObject o = hs.getJSONObject(i);
                WidgetLogic.Habit h = new WidgetLogic.Habit();
                h.id = o.optString("id");
                h.name = o.optString("name");
                h.emoji = o.optString("emoji");
                h.color = o.optString("color");
                h.daily = "daily".equals(o.optString("freq"));
                JSONArray days = o.optJSONArray("days");
                if (days != null) for (int k = 0; k < days.length(); k++) h.days.add(days.getInt(k));
                String cd = o.optString("createdAt", "");
                if (cd.length() >= 10) {
                    try { h.created = LocalDate.parse(cd.substring(0, 10)); } catch (Exception ignored) {}
                }
                h.target = Math.max(1, o.optInt("target", 1));
                JSONObject lm = logs == null ? null : logs.optJSONObject(h.id);
                if (lm != null) {
                    Iterator<String> it = lm.keys();
                    while (it.hasNext()) {
                        String d = it.next();
                        h.logs.put(d, lm.optInt(d, 0));
                    }
                }
                snap.habits.add(h);
            }
        } catch (Exception ignored) {}
        return snap;
    }

    // ------------------------------------------------------------ widget tap

    /**
     * Done / +1 button. A simple habit toggles done <-> not done. A habit with a daily goal
     * (e.g. 5 glasses) goes up by one, and a tap once the goal is met starts it over at 0.
     */
    static synchronized void applyTap(Context c, String habitId) {
        if (habitId == null) return;
        try {
            String raw = prefs(c).getString(KEY_DATA, "");
            if (raw == null || raw.isEmpty()) return;
            JSONObject root = new JSONObject(raw);
            JSONArray hs = root.optJSONArray("habits");
            if (hs == null) return;
            JSONObject habit = null;
            for (int i = 0; i < hs.length(); i++) {
                if (habitId.equals(hs.getJSONObject(i).optString("id"))) { habit = hs.getJSONObject(i); break; }
            }
            if (habit == null) return;

            LocalDate today = WidgetLogic.today();
            String t = today.toString();
            int target = Math.max(1, habit.optInt("target", 1));

            JSONObject logs = root.optJSONObject("logs");
            if (logs == null) { logs = new JSONObject(); root.put("logs", logs); }
            JSONObject lm = logs.optJSONObject(habitId);
            if (lm == null) { lm = new JSONObject(); logs.put(habitId, lm); }

            int cur = lm.optInt(t, 0);
            int next = cur >= target ? 0 : (target > 1 ? cur + 1 : target);
            if (next <= 0) lm.remove(t); else lm.put(t, next);
            if (lm.length() == 0) logs.remove(habitId);

            prefs(c).edit().putString(KEY_DATA, root.toString()).apply();

            // Queue it for the website (absolute count, applied in order; the last one wins).
            JSONArray pending;
            try { pending = new JSONArray(prefs(c).getString(KEY_PENDING, "[]")); }
            catch (Exception e) { pending = new JSONArray(); }
            pending.put(new JSONObject().put("id", habitId).put("date", t).put("count", next));
            prefs(c).edit().putString(KEY_PENDING, pending.toString()).apply();

            // Tell the alarm system too, so a done habit doesn't ring later today.
            markReminderDone(c, habitId, t, next >= target);
        } catch (Exception ignored) {}
    }

    private static void markReminderDone(Context c, String id, String date, boolean done) {
        try {
            JSONArray list = ReminderScheduler.load(c);
            boolean changed = false;
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o != null && id.equals(o.optString("id"))) {
                    o.put("doneDate", done ? date : "");
                    changed = true;
                }
            }
            if (changed) ReminderScheduler.save(c, list.toString());
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------ redraw

    static void refreshAll(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            for (int id : m.getAppWidgetIds(new ComponentName(c, HabitsWidgetProvider.class))) {
                HabitsWidgetProvider.update(c, m, id);
            }
            for (int id : m.getAppWidgetIds(new ComponentName(c, StreakWidgetProvider.class))) {
                StreakWidgetProvider.update(c, m, id);
            }
            scheduleMidnightRefresh(c);
        } catch (Exception ignored) {}
    }

    /** Re-draw just after midnight (India time) so a new day starts fresh even if the app is closed. */
    static void scheduleMidnightRefresh(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            long when = ZonedDateTime.now(WidgetLogic.IST).toLocalDate().plusDays(1)
                    .atStartOfDay(WidgetLogic.IST).toInstant().toEpochMilli() + 20_000L;
            Intent i = new Intent(c, WidgetRefreshReceiver.class).setAction(ACTION_REFRESH);
            PendingIntent pi = PendingIntent.getBroadcast(c, 7001, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.setAndAllowWhileIdle(AlarmManager.RTC, when, pi);
        } catch (Exception ignored) {}
    }

    static PendingIntent openAppIntent(Context c) {
        Intent i = new Intent(c, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, 7002, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private WidgetStore() {}
}
