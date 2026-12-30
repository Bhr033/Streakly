package com.bhargava.streakly;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Bundle;
import android.widget.RemoteViews;

import java.time.LocalDate;
import java.util.List;

/** Widget 2: the daily streak (days in a row with every habit done) + this week, Sunday to Saturday. */
public class StreakWidgetProvider extends AppWidgetProvider {

    private static final int[] DOTS = {R.id.s_dot0, R.id.s_dot1, R.id.s_dot2, R.id.s_dot3, R.id.s_dot4, R.id.s_dot5, R.id.s_dot6};
    private static final int[] LETTERS = {R.id.s_day0, R.id.s_day1, R.id.s_day2, R.id.s_day3, R.id.s_day4, R.id.s_day5, R.id.s_day6};
    private static final String DAY_LETTERS = "SMTWTFS"; // Sunday first

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) update(c, m, id);
        WidgetStore.scheduleMidnightRefresh(c);
    }

    /** Called while you drag the widget bigger or smaller. */
    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle newOptions) {
        update(c, m, id);
    }

    @Override
    public void onEnabled(Context c) {
        WidgetStore.scheduleMidnightRefresh(c);
    }

    static void update(Context c, AppWidgetManager m, int widgetId) {
        WidgetStore.Snapshot snap = WidgetStore.load(c);
        LocalDate today = WidgetLogic.today();

        int streak = WidgetLogic.overallStreak(snap.habits, today);
        List<WidgetLogic.Habit> due = WidgetLogic.dueOn(snap.habits, today);
        int done = 0;
        for (WidgetLogic.Habit h : due) if (WidgetLogic.isDone(h, today)) done++;
        int[] week = WidgetLogic.currentWeek(snap.habits, today);

        // Small widget -> compact layout (no week dots); big enough -> full layout.
        Bundle opt = m.getAppWidgetOptions(widgetId);
        int wDp = opt == null ? 0 : opt.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
        int hDp = opt == null ? 0 : opt.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
        boolean compact = (hDp > 0 && hDp < 100) || (wDp > 0 && wDp < 200);

        RemoteViews rv = new RemoteViews(c.getPackageName(),
                compact ? R.layout.widget_streak_compact : R.layout.widget_streak);
        rv.setTextViewText(R.id.s_number, snap.hasData ? String.valueOf(streak) : "–");
        rv.setTextViewText(R.id.s_label, "day streak");

        String status;
        if (!snap.hasData) status = "Open Streakly to sync";
        else if (due.isEmpty()) status = "Nothing due today";
        else if (done == due.size()) status = "All done today ✓";
        else status = done + "/" + due.size() + " done today";
        rv.setTextViewText(R.id.s_today, status);
        rv.setTextColor(R.id.s_today, (snap.hasData && !due.isEmpty() && done == due.size()) ? 0xFF10B981 : 0xFF9A9AAE);

        for (int i = 0; i < 7 && !compact; i++) {
            rv.setTextViewText(LETTERS[i], String.valueOf(DAY_LETTERS.charAt(i)));
            rv.setTextColor(LETTERS[i], i == WidgetLogic.dow(today) ? 0xFFFFFFFF : 0xFF7A7A8E);
            int color;
            switch (week[i]) {
                case WidgetLogic.DAY_DONE:          color = 0xFF10B981; break; // green
                case WidgetLogic.DAY_MISSED_30:     color = 0xFFEAB308; break; // 1-30% missed: yellow
                case WidgetLogic.DAY_MISSED_50:     color = 0xFFF97316; break; // 31-50% missed: orange
                case WidgetLogic.DAY_MISSED_70:     color = 0xFFEF4444; break; // 51-70% missed: red
                case WidgetLogic.DAY_MISSED_OVER_70:color = 0xFF6B2D3E; break; // 71-100% missed: dim red
                case WidgetLogic.DAY_MISSED:        color = 0xFF6B2D3E; break; // legacy fallback
                case WidgetLogic.DAY_TODAY_PENDING: color = 0xFF7C5CFF; break; // purple
                default:                            color = 0xFF2A2A3A;        // nothing scheduled
            }
            rv.setInt(DOTS[i], "setColorFilter", color);
        }

        rv.setOnClickPendingIntent(R.id.s_root, WidgetStore.openAppIntent(c));
        m.updateAppWidget(widgetId, rv);
    }
}
