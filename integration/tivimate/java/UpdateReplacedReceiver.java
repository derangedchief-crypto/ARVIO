package com.arvio.mergeproof;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;

/** Restore the original Hub's package-replaced fallback across host migration. */
public final class UpdateReplacedReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) return;
        try {
            Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(context.getPackageName(), "ar.tvplayer.tv.ui.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            Bundle creator = null, sender = null;
            if (Build.VERSION.SDK_INT >= 35) {
                ActivityOptions options = ActivityOptions.makeBasic();
                options.setPendingIntentCreatorBackgroundActivityStartMode(
                    Build.VERSION.SDK_INT >= 36 ? ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS :
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                creator = options.toBundle();
            }
            if (Build.VERSION.SDK_INT >= 34) {
                ActivityOptions options = ActivityOptions.makeBasic();
                options.setPendingIntentBackgroundActivityStartMode(
                    Build.VERSION.SDK_INT >= 36 ? ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS :
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                sender = options.toBundle();
            }
            PendingIntent token = PendingIntent.getActivity(context, 7301, launch,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE, creator);
            token.send(context, 0, null, null, null, null, sender);
            android.util.Log.i("HUB_UPDATE", "Package-replaced relaunch requested");
        } catch (Exception error) {
            android.util.Log.e("HUB_UPDATE", "Package-replaced relaunch failed", error);
        }
    }
}
