package com.alfakher.production;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/** Reads the PC's current phone link from the private note (gist) the PC updates at every start. */
class LinkFinder {
    static final String LINK_URL = "https://gist.githubusercontent.com/Mo2026-alt/99ffce59c14f5aa423dc4a0208717480/raw/prodapp-link.txt";

    /** Returns the new link if it changed (and saves it), otherwise null. Never call on the UI thread. */
    static String update(Context ctx) {
        if (LINK_URL.startsWith("@@")) return null;
        SharedPreferences p = ctx.getSharedPreferences("prodapp", Context.MODE_PRIVATE);
        String saved = p.getString("server", "");
        // only follow the note while the app uses the internet link (or has no address yet)
        if (!saved.isEmpty() && !saved.contains("trycloudflare.com")) return null;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(LINK_URL + "?t=" + System.currentTimeMillis()).openConnection();
            c.setConnectTimeout(12000); c.setReadTimeout(12000); c.setUseCaches(false);
            c.setRequestProperty("Cache-Control", "no-cache");
            if (c.getResponseCode() != 200) return null;
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
            String line = r.readLine(); r.close();
            if (line == null) return null;
            line = line.trim();
            if (!line.matches("https://[a-z0-9-]+\\.trycloudflare\\.com/?")) return null;
            if (!line.endsWith("/")) line += "/";
            if (line.equals(saved)) return null;
            p.edit().putString("server", line).apply();
            return line;
        } catch (Exception e) { return null; }
    }
}
