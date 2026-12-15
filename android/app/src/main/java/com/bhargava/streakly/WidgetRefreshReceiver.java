package com.bhargava.streakly;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Fires just after midnight (and after a reboot / clock change) so the widgets show the new day. */
public class WidgetRefreshReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        WidgetStore.refreshAll(c);
    }
}
