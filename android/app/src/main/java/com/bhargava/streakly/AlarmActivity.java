package com.bhargava.streakly;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/** The full-screen alarm: habit name, the time, a big "Turn off" button and "Snooze". */
public class AlarmActivity extends Activity {

    private static AlarmActivity current;

    static void closeIfOpen() {
        final AlarmActivity a = current;
        if (a != null) a.runOnUiThread(a::finish);
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        current = this;

        // Show on top of the lock screen and switch the screen on.
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        build(getIntent());

        if (!AlarmService.ringing) finish(); // opened from an old notification after the alarm ended
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        build(intent);
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private void build(Intent intent) {
        String title = intent == null ? null : intent.getStringExtra("title");
        if (title == null || title.isEmpty()) title = "Habit";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#0a0a0f"));
        root.setPadding(dp(28), dp(40), dp(28), dp(40));

        TextView icon = new TextView(this);
        icon.setText("🔥");
        icon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 64);
        icon.setGravity(Gravity.CENTER);
        root.addView(icon);

        TextView time = new TextView(this);
        time.setText(ZonedDateTime.now(ReminderScheduler.IST).format(DateTimeFormatter.ofPattern("h:mm a")));
        time.setTextColor(Color.WHITE);
        time.setTextSize(TypedValue.COMPLEX_UNIT_SP, 52);
        time.setTypeface(Typeface.DEFAULT_BOLD);
        time.setGravity(Gravity.CENTER);
        time.setPadding(0, dp(12), 0, dp(4));
        root.addView(time);

        TextView name = new TextView(this);
        name.setText(title);
        name.setTextColor(Color.WHITE);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, dp(8), 0, dp(4));
        root.addView(name);

        TextView sub = new TextView(this);
        sub.setText("Time for your habit");
        sub.setTextColor(Color.parseColor("#9a9aae"));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, 0, 0, dp(48));
        root.addView(sub);

        Button off = new Button(this);
        off.setText("Turn off");
        off.setAllCaps(false);
        off.setTextColor(Color.WHITE);
        off.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        off.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable offBg = new GradientDrawable();
        offBg.setColor(Color.parseColor("#7c5cff"));
        offBg.setCornerRadius(dp(36));
        off.setBackground(offBg);
        off.setOnClickListener(v -> sendToService(AlarmService.ACTION_STOP));
        root.addView(off, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(68)));

        Button snooze = new Button(this);
        snooze.setText("Snooze " + AlarmService.SNOOZE_MINUTES + " min");
        snooze.setAllCaps(false);
        snooze.setTextColor(Color.parseColor("#c9b8ff"));
        snooze.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        GradientDrawable snBg = new GradientDrawable();
        snBg.setColor(Color.TRANSPARENT);
        snBg.setStroke(dp(1), Color.parseColor("#3a3a4e"));
        snBg.setCornerRadius(dp(30));
        snooze.setBackground(snBg);
        snooze.setOnClickListener(v -> sendToService(AlarmService.ACTION_SNOOZE));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        lp.topMargin = dp(14);
        root.addView(snooze, lp);

        setContentView(root);
    }

    private void sendToService(String action) {
        Intent i = new Intent(this, AlarmService.class);
        i.setAction(action);
        try { startService(i); } catch (Exception ignored) {}
        finish();
    }

    @Override
    public void onBackPressed() {
        // Back does nothing while ringing — use "Turn off" or "Snooze", like a clock alarm.
        if (!AlarmService.ringing) super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (current == this) current = null;
        super.onDestroy();
    }
}
