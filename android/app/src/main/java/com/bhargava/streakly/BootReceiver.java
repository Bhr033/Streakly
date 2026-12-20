package com.bhargava.streakly;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After the phone restarts (or the app updates), set the reminder alarms again. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        ReminderScheduler.scheduleAll(c);
        NagReceiver.scheduleNext(c); // restart the 1.5-hour habit nudges
        WidgetStore.refreshAll(c); // redraw widgets + re-arm the midnight refresh
    }
}
