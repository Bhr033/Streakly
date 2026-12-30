package com.bhargava.streakly;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

/** Android reports here how the update install went; first it asks us to show its "Install" screen. */
public class InstallResultReceiver extends BroadcastReceiver {
    @Override
    @SuppressWarnings("deprecation")
    public void onReceive(Context c, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String message;
        switch (status) {
            case PackageInstaller.STATUS_PENDING_USER_ACTION:
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm == null) return;
                // Android won't open screens from the background, so wait for the app to return.
                if (MainActivity.inForeground) Updater.showInstaller(c, confirm);
                else Updater.pendingConfirm = confirm;
                return;
            case PackageInstaller.STATUS_SUCCESS:
                return;
            case PackageInstaller.STATUS_FAILURE_ABORTED:
                message = "Installation cancelled. Tap Check for updates to try again.";
                break;
            case PackageInstaller.STATUS_FAILURE_BLOCKED:
                message = "Your phone or Play Protect blocked the installation.";
                break;
            case PackageInstaller.STATUS_FAILURE_CONFLICT:
                message = "This update conflicts with the installed app (different signature).";
                break;
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE:
                message = "This update isn't compatible with your phone.";
                break;
            case PackageInstaller.STATUS_FAILURE_INVALID:
                message = "The downloaded update is damaged.";
                break;
            case PackageInstaller.STATUS_FAILURE_STORAGE:
                message = "Not enough storage to install the update.";
                break;
            default:
                message = "Update didn't install. Please try again.";
        }
        Toast.makeText(c, message, Toast.LENGTH_LONG).show();
    }
}
