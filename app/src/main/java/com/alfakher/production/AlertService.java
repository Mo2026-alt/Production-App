package com.alfakher.production;

// Keeps checking the production PC for new alerts while the app is closed,
// so the phone rings and vibrates. Shows a small "alerts active" notification (Android requires it).
// Author: Mustafa Khattar - Secondary Packaging

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

public class AlertService extends Service {
    static final String CH = "prod_service_v1";
    private volatile boolean running = false;
    private Thread worker;

    public static void start(Context ctx) {
        try {
            Intent i = new Intent(ctx, AlertService.class);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i); else ctx.startService(i);
        } catch (Exception e) { }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH, "تشغيل التنبيهات · Alerts running", NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false); nm.createNotificationChannel(ch);
        }
        PendingIntent open = PendingIntent.getActivity(this, 3, new Intent(this, MainActivity.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        Notification n = b.setSmallIcon(android.R.drawable.stat_notify_sync_noanim).setContentTitle("Al Fakher Production")
            .setContentText("التنبيهات مفعّلة · Alerts are on").setOngoing(true).setContentIntent(open).build();
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(11, n, 1 << 30 /* FOREGROUND_SERVICE_TYPE_SPECIAL_USE */);
            else startForeground(11, n);
        } catch (Exception e) { stopSelf(); return START_NOT_STICKY; }
        if (!running) {
            running = true;
            worker = new Thread(new Runnable() { public void run() {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                while (running) {
                    PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "prodapp:check");
                    try { wl.acquire(20000); AlertReceiver.check(AlertService.this); } catch (Exception e) { } finally { try { if (wl.isHeld()) wl.release(); } catch (Exception e) { } }
                    int sec = getSharedPreferences("prodapp", MODE_PRIVATE).getInt("poll_s", 60);
                    if (SirenService.on) sec = Math.min(sec, 15);
                    try { Thread.sleep(sec * 1000L); } catch (InterruptedException e) { break; }
                }
            } });
            worker.start();
        }
        return START_STICKY;
    }

    @Override public void onDestroy() { running = false; if (worker != null) worker.interrupt(); super.onDestroy(); }
}
