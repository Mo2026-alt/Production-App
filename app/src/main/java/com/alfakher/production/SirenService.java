package com.alfakher.production;

// Non-stop SAFETY siren: loud alarm sound in a loop + vibration + a notification that cannot be swiped away.
// It does NOT stop from the phone - it stops only when the production PC says the alert was answered
// ("I'm coming" pressed in the app). Author: Mustafa Khattar - Secondary Packaging

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;

public class SirenService extends Service {
    static final String CH = "prod_siren_v1";
    static volatile boolean on = false;
    private MediaPlayer mp;
    private Vibrator vib;
    private PowerManager.WakeLock wl;
    private int oldVol = -1;

    static void start(Context ctx, String title, String text) {
        try {
            Intent i = new Intent(ctx, SirenService.class).putExtra("t", title).putExtra("x", text);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i); else ctx.startService(i);
        } catch (Exception e) { direct(ctx.getApplicationContext()); }
    }
    static void stop(Context ctx) {
        if (on) { try { ctx.stopService(new Intent(ctx, SirenService.class)); } catch (Exception e) { } }
        if (dmp != null) { try { dmp.stop(); dmp.release(); } catch (Exception e) { } dmp = null; on = false; try { ((Vibrator) ctx.getSystemService(VIBRATOR_SERVICE)).cancel(); } catch (Exception e) { } }
    }
    // fallback when Android refuses to start the siren service from the background: play from here
    private static MediaPlayer dmp;
    static void direct(Context ctx) {
        try {
            Uri u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM); if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            dmp = new MediaPlayer(); dmp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
            dmp.setDataSource(ctx, u); dmp.setLooping(true); dmp.prepare(); dmp.start(); on = true;
            Vibrator v = (Vibrator) ctx.getSystemService(VIBRATOR_SERVICE); long[] pat = new long[]{0, 1000, 400, 1000, 400};
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(pat, 0)); else v.vibrate(pat, 0);
        } catch (Exception e) { }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String title = intent != null ? intent.getStringExtra("t") : null; if (title == null) title = "🚨 SAFETY ALERT";
        String text = intent != null ? intent.getStringExtra("x") : null; if (text == null) text = "";
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH, "🚨 صفارة السلامة · Safety siren", NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(null, null); ch.enableVibration(false); ch.setBypassDnd(true); ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
        Intent oi = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("open", "me");
        PendingIntent open = PendingIntent.getActivity(this, 9, oi, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle(title)
         .setContentText(text + "\nافتح التطبيق واضغط «أنا قادم» · Open the app and press “I'm coming”")
         .setStyle(new Notification.BigTextStyle().bigText(text + "\n\nافتح التطبيق واضغط «أنا قادم» لإيقاف الصفارة\nOpen the app and press “I'm coming” to stop the siren"))
         .setOngoing(true).setAutoCancel(false).setContentIntent(open).setFullScreenIntent(open, true).setCategory(Notification.CATEGORY_ALARM);
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_MAX);
        Notification n = b.build(); n.flags |= Notification.FLAG_NO_CLEAR | Notification.FLAG_INSISTENT;
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(12, n, 1 << 30); else startForeground(12, n);
        } catch (Exception e) { nm.notify(12, n); }
        if (!on) {
            on = true;
            try { PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE); wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "prodapp:siren"); wl.acquire(60 * 60 * 1000L); } catch (Exception e) { }
            // alarm volume to the maximum while the siren runs (put back afterwards)
            try { AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE); oldVol = am.getStreamVolume(AudioManager.STREAM_ALARM); am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0); } catch (Exception e) { }
            try {
                Uri u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
                if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
                mp = new MediaPlayer();
                mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                mp.setDataSource(this, u); mp.setLooping(true); mp.prepare(); mp.start();
            } catch (Exception e) { }
            try {
                vib = (Vibrator) getSystemService(VIBRATOR_SERVICE);
                long[] pat = new long[]{0, 1000, 400, 1000, 400};
                if (Build.VERSION.SDK_INT >= 26) vib.vibrate(VibrationEffect.createWaveform(pat, 0)); else vib.vibrate(pat, 0);
            } catch (Exception e) { }
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        on = false;
        try { if (mp != null) { mp.stop(); mp.release(); } } catch (Exception e) { }
        try { if (vib != null) vib.cancel(); } catch (Exception e) { }
        try { if (oldVol >= 0) ((AudioManager) getSystemService(AUDIO_SERVICE)).setStreamVolume(AudioManager.STREAM_ALARM, oldVol, 0); } catch (Exception e) { }
        try { if (wl != null && wl.isHeld()) wl.release(); } catch (Exception e) { }
        try { ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(12); } catch (Exception e) { }
        super.onDestroy();
    }
}
