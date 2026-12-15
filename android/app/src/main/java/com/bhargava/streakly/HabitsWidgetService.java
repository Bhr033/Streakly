package com.bhargava.streakly;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.StrikethroughSpan;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Feeds the scrollable habit list of the "Habits" widget. */
public class HabitsWidgetService extends RemoteViewsService {

    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new Factory(getApplicationContext());
    }

    private static final class Factory implements RemoteViewsFactory {
        private final Context ctx;
        private List<WidgetLogic.Habit> items = new ArrayList<>();
        private LocalDate today = WidgetLogic.today();

        Factory(Context c) { ctx = c; }

        @Override public void onCreate() {}

        @Override
        public void onDataSetChanged() {
            today = WidgetLogic.today();
            items = WidgetLogic.dueOn(WidgetStore.load(ctx).habits, today);
        }

        @Override public void onDestroy() { items = new ArrayList<>(); }
        @Override public int getCount() { return items.size(); }
        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public boolean hasStableIds() { return true; }
        @Override public long getItemId(int position) {
            return position < items.size() ? items.get(position).id.hashCode() : position;
        }

        @Override
        public RemoteViews getViewAt(int position) {
            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_habit_item);
            if (position >= items.size()) return rv;
            WidgetLogic.Habit h = items.get(position);

            int cur = WidgetLogic.count(h, today);
            boolean done = cur >= h.target;
            int color = parse(h.color, 0xFF7C5CFF);

            String label = (h.emoji.isEmpty() ? "" : h.emoji + " ") + WidgetLogic.shortName(h.name);
            SpannableString name = new SpannableString(label);
            if (done) name.setSpan(new StrikethroughSpan(), 0, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            rv.setTextViewText(R.id.w_name, name);
            rv.setTextColor(R.id.w_name, done ? 0xFF7A7A8E : Color.WHITE);

            rv.setInt(R.id.w_dot, "setColorFilter", color);

            if (h.target > 1) {
                rv.setViewVisibility(R.id.w_progress, android.view.View.VISIBLE);
                rv.setTextViewText(R.id.w_progress, Math.min(cur, h.target) + "/" + h.target);
            } else {
                rv.setViewVisibility(R.id.w_progress, android.view.View.GONE);
            }

            if (done) {
                rv.setInt(R.id.w_btn_bg, "setColorFilter", color);
                rv.setTextViewText(R.id.w_btn_label, "✓");
                rv.setTextColor(R.id.w_btn_label, Color.WHITE);
            } else {
                rv.setInt(R.id.w_btn_bg, "setColorFilter", 0xFF2B2B3D);
                rv.setTextViewText(R.id.w_btn_label, h.target > 1 ? "+1" : "Done");
                rv.setTextColor(R.id.w_btn_label, 0xFFC9B8FF);
            }

            Intent fill = new Intent();
            fill.putExtra("id", h.id);
            rv.setOnClickFillInIntent(R.id.w_btn, fill);
            return rv;
        }

        private static int parse(String hex, int fallback) {
            try { return Color.parseColor(hex); } catch (Exception e) { return fallback; }
        }
    }
}
