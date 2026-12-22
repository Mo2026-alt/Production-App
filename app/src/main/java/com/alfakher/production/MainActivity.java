package com.alfakher.production;

// Al Fakher Production App - Android shell
// Author: Mustafa Khattar - Secondary Packaging
// Opens the Production App served from the production PC on the plant Wi-Fi.

import android.app.Activity;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

public class MainActivity extends Activity {
    private WebView web;
    private SharedPreferences prefs;
    private static final String SETUP = "file:///android_asset/setup.html";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        // Block screenshots and screen recording inside the app (also hides it in the recent-apps preview)
        getWindow().setFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE, android.view.WindowManager.LayoutParams.FLAG_SECURE);
        prefs = getSharedPreferences("prodapp", MODE_PRIVATE);
        web = new WebView(this);
        web.setBackgroundColor(0xFF0F1115);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setAllowFileAccess(true);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()) followLinkOr(SETUP + "?offline=1");
            }
            @Override
            public void onReceivedHttpError(WebView v, WebResourceRequest req, WebResourceResponse res) {
                // Cloudflare 1033/502/530 when the PC link is down -> show our own screen
                if (req.isForMainFrame() && res.getStatusCode() >= 500) followLinkOr(SETUP + "?offline=1");
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                return false;
            }
        });
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7);
        AlertReceiver.schedule(this);
        AlertService.start(this);
        askBatteryOnce();
        String server = prefs.getString("server", "");
        if (b != null) web.restoreState(b);
        else web.loadUrl(server.isEmpty() ? SETUP : server);
        // PC link may have changed after a restart: read the note and move there by itself
        new Thread(new Runnable() { public void run() {
            final String n = LinkFinder.update(MainActivity.this);
            if (n != null) runOnUiThread(new Runnable() { public void run() { web.loadUrl(n); } });
        } }).start();
    }

    private volatile boolean following = false;
    /** Old link failed: try the latest link from the PC's note; if none is newer, show fallback. */
    void followLinkOr(final String fallback) {
        if (following) { web.loadUrl(fallback); return; }
        following = true;
        new Thread(new Runnable() { public void run() {
            final String n = LinkFinder.update(MainActivity.this);
            runOnUiThread(new Runnable() { public void run() {
                following = false;
                web.loadUrl(n != null ? n : fallback);
            } });
        } }).start();
    }

    // Ask once to let the app run in the background, so alerts can ring when the app is closed
    private void askBatteryOnce() {
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            if (pm.isIgnoringBatteryOptimizations(getPackageName()) || prefs.getBoolean("asked_battery", false)) return;
            prefs.edit().putBoolean("asked_battery", true).apply();
            android.content.Intent i = new android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(android.net.Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) { }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    public void onBackPressed() {
        String cu = web.getUrl();
        if (web.canGoBack() && cu != null && !cu.startsWith(SETUP)) web.goBack();
        else super.onBackPressed();
    }

    static String normalize(String a) {
        a = a.trim().replace(" ", "");
        if (a.isEmpty()) return "";
        boolean hasScheme = a.startsWith("http://") || a.startsWith("https://");
        String probe = hasScheme ? a : "http://" + a;
        Uri u = Uri.parse(probe);
        String host = u.getHost();
        if (host == null || host.isEmpty()) return "";
        boolean isIp = host.matches("[0-9.]+") || host.equals("localhost");
        String scheme = hasScheme ? u.getScheme() : (isIp ? "http" : "https");
        int port = u.getPort();
        if (port == -1 && isIp) port = 8090;
        return scheme + "://" + host + (port == -1 ? "" : ":" + port) + "/";
    }

    class Bridge {
        @JavascriptInterface public String getServer() { return prefs.getString("server", ""); }
        @JavascriptInterface public void saveServer(final String addr) {
            final String url = normalize(addr);
            if (url.isEmpty()) return;
            prefs.edit().putString("server", url).apply();
            runOnUiThread(new Runnable() { public void run() { web.loadUrl(url); } });
        }
        @JavascriptInterface public void retry() {
            final String url = prefs.getString("server", "");
            runOnUiThread(new Runnable() { public void run() { web.loadUrl(url.isEmpty() ? SETUP : url); } });
        }
        @JavascriptInterface public void changeServer() {
            runOnUiThread(new Runnable() { public void run() { web.loadUrl(SETUP + "?change=1"); } });
        }
        @JavascriptInterface public String version() { return "1.8"; }
        @JavascriptInterface public void setUser(String pin) { prefs.edit().putString("user_pin", pin == null ? "" : pin).remove("last_batch").apply(); }
        @JavascriptInterface public void newAlert(String key, String title, String text) { AlertReceiver.handle(MainActivity.this, key, title, text); }
    }
}
