package com.bhargava.streakly;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

/** Health Connect requires a screen that explains why the app reads health data. */
public class StepsPrivacyActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView text = new TextView(this);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        text.setPadding(pad, pad * 3, pad, pad);
        text.setTextSize(16);
        text.setText("Streakly reads your daily step count from Health Connect only to mark your step "
                + "habits as done. It never changes your health data. The completion of a habit is saved "
                + "to your Streakly account; for habits that count steps, the step total is saved too.");
        setContentView(text);
    }
}
