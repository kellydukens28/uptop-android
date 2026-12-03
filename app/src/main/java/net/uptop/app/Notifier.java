package net.uptop.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Kreye kanal yo epi montre notifikasyon Android yo. */
final class Notifier {
    static final String CH_MAIN = "uptop_main";
    static final String CH_SERVICE = "uptop_service";
    static final int SUMMARY_ID = 770001;

    static void channels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel main = new NotificationChannel(CH_MAIN, c.getString(R.string.channel_name), NotificationManager.IMPORTANCE_HIGH);
        main.enableVibration(true);
        main.setShowBadge(true);
        nm.createNotificationChannel(main);
        NotificationChannel svc = new NotificationChannel(CH_SERVICE, c.getString(R.string.realtime_text), NotificationManager.IMPORTANCE_MIN);
        svc.setShowBadge(false);
        nm.createNotificationChannel(svc);
    }

    static PendingIntent open(Context c, String url, int req) {
        Intent i = new Intent(c, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (url != null && !url.isEmpty()) i.putExtra("open_url", url);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getActivity(c, req, i, flags);
    }

    static void show(Context c, int id, String title, String body, String url) {
        channels(c);
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH_MAIN) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_stat_notify)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setColor(c.getColor(R.color.notif_color))
                .setAutoCancel(true)
                .setContentIntent(open(c, url, id));
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL);
        c.getSystemService(NotificationManager.class).notify(id, b.build());
    }

    private Notifier() {}
}
