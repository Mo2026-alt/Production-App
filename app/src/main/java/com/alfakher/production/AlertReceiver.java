package com.alfakher.production;

// Checks the production PC for a new alert and rings + vibrates the phone.
// Author: Mustafa Khattar - Secondary Packaging

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.os.Build;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONObject;

public class AlertReceiver extends BroadcastReceiver {
    static final String CHANNEL = "prod_alerts_v1";

    @Override
    public void onReceive(final Context ctx, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) { schedule(ctx); AlertService.start(ctx); return; }
        final PendingResult pr = goAsync();
        new Thread(new Runnable() { public void run() {
            try { check(ctx); } catch (Exception e) { } finally { pr.finish(); }
        } }).start();
    }

    static void schedule(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, 1, new Intent(ctx, AlertReceiver.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 60000, AlarmManager.INTERVAL_FIFTEEN_MINUTES, pi);
    }

    /** The PC link stopped working: read its latest link from the note (at most every 5 minutes). */
    static void followLink(Context ctx, SharedPreferences p) {
        long now = System.currentTimeMillis();
        if (now - p.getLong("last_link_check", 0) < 5 * 60 * 1000) return;
        p.edit().putLong("last_link_check", now).apply();
        LinkFinder.update(ctx);
    }

    static void check(Context ctx) throws Exception {
        SharedPreferences p = ctx.getSharedPreferences("prodapp", Context.MODE_PRIVATE);
        String server = p.getString("server", "");
        if (server.isEmpty()) return;
        String user = p.getString("user_pin", "");
        String q = user.isEmpty() ? "" : "?k=" + java.net.URLEncoder.encode(user, "UTF-8");
        HttpURLConnection c = (HttpURLConnection) new URL(server + "api/latest-alert" + q).openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(15000);
        int code;
        try { code = c.getResponseCode(); } catch (Exception e) { followLink(ctx, p); throw e; }
        if (code != 200) { if (code >= 500) followLink(ctx, p); return; }
        BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
        StringBuilder sb = new StringBuilder(); String line; while ((line = r.readLine()) != null) sb.append(line); r.close();
        JSONObject o = new JSONObject(sb.toString());
        String title = o.optString("title_ar", "");
        if (title.isEmpty()) title = o.optString("title_en", "");
        handle(ctx, o.optString("key", ""), title, o.optString("text_ar", "") + "\n" + o.optString("text_en", ""));
        // personal channel: batch requests for Quality, answers for the foreman who asked
        handleKey(ctx, "last_batch", o.optString("bkey", ""), o.optString("btitle", ""), o.optString("btext", ""));
        // foremen: messages from the planner
        handleKey(ctx, "last_pmsg", o.optString("fkey", ""), o.optString("ftitle", ""), o.optString("ftext", ""));
        // SAFETY: non-stop siren until the officer presses "I'm coming" in the app (the PC then sends siren = 0)
        if (o.optInt("siren", 0) == 1) { if (!SirenService.on) SirenService.start(ctx, o.optString("stitle", "🚨 SAFETY ALERT"), o.optString("stext", "")); }
        else SirenService.stop(ctx);
        p.edit().putInt("poll_s", Math.max(10, Math.min(120, o.optInt("poll", 60)))).apply();
        // Quality: keeps ringing every 2 minutes while batch requests are still waiting for an answer
        int pending = o.optInt("pending", 0);
        long now = System.currentTimeMillis();
        if (pending > 0) {
            if (now - p.getLong("last_nag", 0) >= 2 * 60 * 1000) {
                p.edit().putLong("last_nag", now).apply();
                urgent(ctx, o.optString("ptitle", "Batch requests waiting"), o.optString("ptext", ""));
            }
        } else if (p.getLong("last_nag", 0) != 0) {
            p.edit().putLong("last_nag", 0).apply();
            ((NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(4242);
        }
    }

    static final String URGENT = "prod_urgent_v1";
    /** loud alarm-style alert that replaces itself (one notification), used for Quality's waiting batch requests */
    static void urgent(Context ctx, String title, String text) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        long[] vib = new long[]{0, 800, 300, 800, 300, 800, 300, 1200};
        android.net.Uri snd = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (snd == null) snd = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(URGENT, "طلبات الخلطات العاجلة · Waiting batch requests", NotificationManager.IMPORTANCE_HIGH);
            ch.enableVibration(true); ch.setVibrationPattern(vib); ch.setBypassDnd(true);
            ch.setSound(snd, new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
            nm.createNotificationChannel(ch);
        }
        PendingIntent open = PendingIntent.getActivity(ctx, 5, new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(ctx, URGENT) : new Notification.Builder(ctx);
        b.setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle(title).setContentText(text)
         .setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(open).setCategory(Notification.CATEGORY_ALARM);
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_MAX).setVibrate(vib).setSound(snd);
        nm.notify(4242, b.build());
    }

    // shows the alert once per new key; the first key ever seen is only remembered (no old alerts on install)
    static void handle(Context ctx, String key, String title, String text) { handleKey(ctx, "last_alert", key, "📢 " + title, text); }

    static synchronized void handleKey(Context ctx, String pref, String key, String title, String text) {
        if (key == null || key.isEmpty()) return;
        SharedPreferences p = ctx.getSharedPreferences("prodapp", Context.MODE_PRIVATE);
        String last = p.getString(pref, "");
        if (key.equals(last)) return;
        p.edit().putString(pref, key).apply();
        if (last.isEmpty()) return;
        notifyNow(ctx, title, text);
    }

    static void notifyNow(Context ctx, String title, String text) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        long[] vib = new long[]{0, 500, 200, 500, 200, 800};
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "تنبيهات الإنتاج · Production alerts", NotificationManager.IMPORTANCE_HIGH);
            ch.enableVibration(true); ch.setVibrationPattern(vib);
            ch.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build());
            nm.createNotificationChannel(ch);
        }
        PendingIntent open = PendingIntent.getActivity(ctx, 2, new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(ctx, CHANNEL) : new Notification.Builder(ctx);
        b.setSmallIcon(android.R.drawable.stat_notify_chat).setContentTitle(title).setContentText(text)
         .setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(open);
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_HIGH).setVibrate(vib).setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION));
        nm.notify((int) (System.currentTimeMillis() % 100000), b.build());
    }
}
