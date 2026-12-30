package com.bhargava.streakly;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.health.connect.AggregateRecordsRequest;
import android.health.connect.AggregateRecordsResponse;
import android.health.connect.HealthConnectException;
import android.health.connect.HealthConnectManager;
import android.health.connect.TimeInstantRangeFilter;
import android.health.connect.datatypes.StepsRecord;
import android.os.Build;
import android.os.OutcomeReceiver;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.ZoneId;

/** Reads daily step totals from Health Connect (built into Android 14+) and hands them to the website. */
final class StepSync {
    static final String PERMISSION = "android.permission.health.READ_STEPS";
    static final int REQUEST = 5;
    // The website counts days in India time, so steps must be split the same way.
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    static String status(Activity a) {
        if (Build.VERSION.SDK_INT < 34) return "unsupported";
        return a.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED ? "ready" : "needs_permission";
    }

    /** Asks for the permission; if Android won't show the question again, opens the settings screen. */
    static void connect(Activity a) {
        if (Build.VERSION.SDK_INT < 34) return;
        android.content.SharedPreferences p = a.getSharedPreferences("streakly_app", Activity.MODE_PRIVATE);
        if (p.getBoolean("asked_steps", false) && !a.shouldShowRequestPermissionRationale(PERMISSION)) {
            try {
                a.startActivity(new Intent(HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS)
                        .putExtra(Intent.EXTRA_PACKAGE_NAME, a.getPackageName()));
                return;
            } catch (Exception ignored) {}
        }
        p.edit().putBoolean("asked_steps", true).apply();
        a.requestPermissions(new String[]{PERMISSION}, REQUEST);
    }

    /** datesJson is a list like ["2026-12-30"]. Each total is sent to the website's onSteps(date, steps). */
    static void read(Activity a, WebView web, String datesJson) {
        if (Build.VERSION.SDK_INT < 34 || !"ready".equals(status(a))) return;
        try {
            HealthConnectManager health = a.getSystemService(HealthConnectManager.class);
            if (health == null) return;
            JSONArray dates = new JSONArray(datesJson);
            for (int i = 0; i < dates.length() && i < 7; i++) {
                final String date = dates.getString(i);
                LocalDate day = LocalDate.parse(date);
                AggregateRecordsRequest<Long> request = new AggregateRecordsRequest.Builder<Long>(
                        new TimeInstantRangeFilter.Builder()
                                .setStartTime(day.atStartOfDay(ZONE).toInstant())
                                .setEndTime(day.plusDays(1).atStartOfDay(ZONE).toInstant())
                                .build())
                        .addAggregationType(StepsRecord.STEPS_COUNT_TOTAL)
                        .build();
                health.aggregate(request, a.getMainExecutor(),
                        new OutcomeReceiver<AggregateRecordsResponse<Long>, HealthConnectException>() {
                            @Override
                            public void onResult(AggregateRecordsResponse<Long> response) {
                                Long steps = response.get(StepsRecord.STEPS_COUNT_TOTAL);
                                if (steps == null || a.isDestroyed()) return;
                                web.evaluateJavascript("if(typeof onSteps==='function')onSteps("
                                        + JSONObject.quote(date) + "," + steps.longValue() + ");", null);
                            }

                            @Override
                            public void onError(HealthConnectException error) {
                                android.util.Log.w("Streakly", "Couldn't read steps", error);
                            }
                        });
            }
        } catch (Exception e) {
            android.util.Log.w("Streakly", "Couldn't read steps", e);
        }
    }
}
