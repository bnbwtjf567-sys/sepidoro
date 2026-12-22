package com.sepidoro.app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import androidx.core.app.NotificationCompat;

/**
 * Handles background timer completion alarms on Android 5.0 (API 21) through Android 14+.
 */
public class TimerAlarmReceiver extends BroadcastReceiver {
    public static final String CHANNEL_ID = "sepidoro_timer_alerts";
    public static final String EXTRA_PHASE = "extra_phase";
    public static final String EXTRA_NOTIF_ID = "extra_notif_id";

    @Override
    public void onReceive(Context context, Intent intent) {
        String phaseRaw = intent.getStringExtra(EXTRA_PHASE);
        int notifId = intent.getIntExtra(EXTRA_NOTIF_ID, 1001);
        Models.Phase phase = Models.Phase.fromRaw(phaseRaw);

        boolean isFocus = (phase == Models.Phase.FOCUS);
        String title = isFocus ? "Focus complete" : "Break complete";
        String body = isFocus ? "Time for a break." : "Ready for your next focus session?";

        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        Uri soundUri = Uri.parse("android.resource://" + context.getPackageName() + "/" + R.raw.chime);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Sepidoro Timer Alerts",
                    NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Alerts when focus or break sessions end");
            channel.setSound(soundUri, null);
            nm.createNotificationChannel(channel);
        }

        Intent openIntent = new Intent(context, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent contentIntent = PendingIntent.getActivity(context, 0, openIntent, flags);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_timer)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setDefaults(NotificationCompat.DEFAULT_VIBRATE);

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            builder.setSound(soundUri);
        }

        nm.notify(notifId, builder.build());
    }
}
