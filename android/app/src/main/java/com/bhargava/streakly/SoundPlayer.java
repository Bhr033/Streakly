package com.bhargava.streakly;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Finds the sound for a reminder and plays short previews in the picker. */
public class SoundPlayer {

    /** Sounds bundled inside the app (res/raw/alarm_<name>.wav). */
    static final Set<String> BUNDLED = new HashSet<>(Arrays.asList(
            "classic", "digital", "bell", "chime", "melody", "siren", "gentle"));

    private static MediaPlayer preview;
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final Runnable STOP = SoundPlayer::stopPreview;

    /** Sound to ring for this choice: "default" = phone alarm tone, "ringtone" = phone ringtone, or a bundled name. */
    static Uri uriFor(Context c, String key) {
        if (key != null && BUNDLED.contains(key)) {
            int id = c.getResources().getIdentifier("alarm_" + key, "raw", c.getPackageName());
            if (id != 0) return Uri.parse("android.resource://" + c.getPackageName() + "/" + id);
        }
        Uri u = null;
        if ("ringtone".equals(key)) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        return u;
    }

    /** Plays a few seconds of a sound so you can hear it before choosing it. */
    static synchronized void preview(Context c, String key) {
        stopPreview();
        Uri uri = uriFor(c, key);
        if (uri == null) return;
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            mp.setDataSource(c.getApplicationContext(), uri);
            mp.setLooping(true);
            mp.prepare();
            mp.start();
            preview = mp;
            H.postDelayed(STOP, 5000);
        } catch (Exception e) {
            preview = null;
        }
    }

    static synchronized void stopPreview() {
        H.removeCallbacks(STOP);
        if (preview != null) {
            try { preview.stop(); } catch (Exception ignored) {}
            try { preview.release(); } catch (Exception ignored) {}
            preview = null;
        }
    }
}
