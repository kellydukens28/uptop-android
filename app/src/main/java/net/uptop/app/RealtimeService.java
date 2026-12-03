package net.uptop.app;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;

/**
 * Mòd tan reyèl (admin aktive l): yon sèvis ki tcheke notifikasyon yo chak kèk segonn.
 * Android mande yon ti notifikasyon fiks pou kalite sèvis sa a.
 */
public class RealtimeService extends Service {
    private HandlerThread thread;
    private Handler handler;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            Context c = getApplicationContext();
            if (!Prefs.realtime(c) || Prefs.token(c).isEmpty()) { stopSelf(); return; }
            Api.poll(c);
            handler.postDelayed(this, Prefs.interval(c) * 1000L);
        }
    };

    /** Lanse oswa kanpe sèvis la dapre paramèt admin lan. */
    static void sync(Context c) {
        try {
            Intent i = new Intent(c, RealtimeService.class);
            if (Prefs.realtime(c) && !Prefs.token(c).isEmpty()) {
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
            } else {
                c.stopService(i);
            }
        } catch (Exception ignored) { /* Android ka refize lanse l nan background; JobScheduler ap kontinye travay */ }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Notifier.channels(this);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, Notifier.CH_SERVICE) : new Notification.Builder(this);
        Notification n = b.setSmallIcon(R.drawable.ic_stat_notify)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.realtime_text))
                .setContentIntent(Notifier.open(this, "", 1))
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(9901, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(9901, n);
        thread = new HandlerThread("uptop-realtime");
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.post(tick);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) { return START_STICKY; }

    @Override
    public void onDestroy() {
        if (handler != null) handler.removeCallbacksAndMessages(null);
        if (thread != null) thread.quitSafely();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
