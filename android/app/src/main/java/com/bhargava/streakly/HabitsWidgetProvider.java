package com.bhargava.streakly;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.widget.RemoteViews;

import java.time.LocalDate;
import java.util.List;

/** Widget 1: today's habits, a scrollable list, each with a Done button. */
public class HabitsWidgetProvider extends AppWidgetProvider {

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

    @Override
    public void onReceive(Context c, Intent intent) {
        if (WidgetStore.ACTION_TAP.equals(intent.getAction())) {
            WidgetStore.applyTap(c, intent.getStringExtra("id"));
            WidgetStore.refreshAll(c); // update both widgets straight away
            return;
        }
        super.onReceive(c, intent);
    }

    static void update(Context c, AppWidgetManager m, int widgetId) {
        WidgetStore.Snapshot snap = WidgetStore.load(c);
        LocalDate today = WidgetLogic.today();
        List<WidgetLogic.Habit> due = WidgetLogic.dueOn(snap.habits, today);
        int done = 0;
        for (WidgetLogic.Habit h : due) if (WidgetLogic.isDone(h, today)) done++;

        RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.widget_habits);
        rv.setTextViewText(R.id.w_count, due.isEmpty() ? "" : done + "/" + due.size());
        rv.setTextViewText(R.id.w_empty, !snap.hasData
                ? "Open Streakly once to\nsign in and sync"
                : "No habits due today 🎉");
        rv.setOnClickPendingIntent(R.id.w_header, WidgetStore.openAppIntent(c));

        Intent svc = new Intent(c, HabitsWidgetService.class);
        svc.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        svc.setData(Uri.parse(svc.toUri(Intent.URI_INTENT_SCHEME)));
        rv.setRemoteAdapter(R.id.w_list, svc);
        rv.setEmptyView(R.id.w_list, R.id.w_empty);

        // One template for every row's button; each row fills in which habit it is.
        Intent tpl = new Intent(c, HabitsWidgetProvider.class).setAction(WidgetStore.ACTION_TAP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        rv.setPendingIntentTemplate(R.id.w_list, PendingIntent.getBroadcast(c, 7003, tpl, flags));

        m.updateAppWidget(widgetId, rv);
        m.notifyAppWidgetViewDataChanged(widgetId, R.id.w_list);
    }
}
