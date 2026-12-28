package com.alfakher.production;

// Al Fakher Production App - Android shell
// Author: Mustafa Khattar - Secondary Packaging
// Opens the Production App served from the production PC on the plant Wi-Fi.

import android.app.Activity;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.Intent;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.ValueCallback;
import android.webkit.URLUtil;
import android.widget.Toast;
import java.io.File;
import java.util.ArrayList;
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
    private static final int PICK_PHOTO = 42;
    private ValueCallback<Uri[]> photoCb;
    private Uri cameraUri;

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
        web.setWebChromeClient(new WebChromeClient() {
            // photo buttons in the app: camera or gallery
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (photoCb != null) photoCb.onReceiveValue(null);
                photoCb = cb; cameraUri = null;
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE); pick.setType("image/*");
                if (params != null && params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                ArrayList<Intent> extra = new ArrayList<Intent>();
                try {
                    File f = new File(PhotoProvider.dir(MainActivity.this), "photo_" + System.currentTimeMillis() + ".jpg");
                    cameraUri = PhotoProvider.uriFor(f);
                    Intent cam = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                    cam.putExtra(MediaStore.EXTRA_OUTPUT, cameraUri);
                    cam.setClipData(ClipData.newRawUri("photo", cameraUri));
                    cam.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    if (cam.resolveActivity(getPackageManager()) != null) extra.add(cam);
                } catch (Exception e) { cameraUri = null; }
                Intent chooser = Intent.createChooser(pick, "📷");
                if (!extra.isEmpty()) chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, extra.toArray(new Intent[0]));
                try { startActivityForResult(chooser, PICK_PHOTO); }
                catch (Exception e) { photoCb = null; cb.onReceiveValue(null); return false; }
                return true;
            }
        });
        // Excel files (planner export) download into the phone's Downloads folder
        web.setDownloadListener(new android.webkit.DownloadListener() {
            public void onDownloadStart(String url, String ua, String disp, String mime, long len) { download(url, disp, mime); }
        });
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

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req != PICK_PHOTO) { super.onActivityResult(req, res, data); return; }
        ValueCallback<Uri[]> cb = photoCb; photoCb = null;
        if (cb == null) return;
        Uri[] out = null;
        if (res == RESULT_OK) {
            if (data != null && data.getClipData() != null) {
                ClipData cd = data.getClipData(); out = new Uri[cd.getItemCount()];
                for (int i = 0; i < cd.getItemCount(); i++) out[i] = cd.getItemAt(i).getUri();
            } else if (data != null && data.getData() != null) {
                out = new Uri[]{ data.getData() };
            } else if (cameraUri != null) {
                File f = new File(PhotoProvider.dir(this), cameraUri.getLastPathSegment());
                if (f.exists() && f.length() > 0) out = new Uri[]{ cameraUri };
            }
        }
        cb.onReceiveValue(out);
    }

    void download(String url, String disp, String mime) {
        try {
            String name = URLUtil.guessFileName(url, disp, mime);
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            r.setMimeType(mime != null ? mime : "application/octet-stream");
            r.setTitle(name);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            ((DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(r);
            Toast.makeText(this, "⬇ " + name, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception x) { }
        }
    }

    class Bridge {
        @JavascriptInterface public void download(final String url) {
            runOnUiThread(new Runnable() { public void run() {
                MainActivity.this.download(url, "attachment; filename=\"Planner history.xlsx\"", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            } });
        }
        @JavascriptInterface public String getServer() { return prefs.getString("server", ""); }
        @JavascriptInterface public void saveServer(final String addr) {
            final String url = normalize(addr);
            if (url.isEmpty()) return;
            prefs.edit().putString("server", url).apply();
            runOnUiThread(new Runnable() { public void run() { web.loadUrl(url); } });
        }
        @JavascriptInterface public void retry() {
            // check the PC's newest link first, then try again
            new Thread(new Runnable() { public void run() {
                LinkFinder.update(MainActivity.this);
                final String url = prefs.getString("server", "");
                runOnUiThread(new Runnable() { public void run() { web.loadUrl(url.isEmpty() ? SETUP : url); } });
            } }).start();
        }
        @JavascriptInterface public void changeServer() {
            runOnUiThread(new Runnable() { public void run() { web.loadUrl(SETUP + "?change=1"); } });
        }
        @JavascriptInterface public String version() { return "1.12"; }
        @JavascriptInterface public void setUser(String pin) { prefs.edit().putString("user_pin", pin == null ? "" : pin).remove("last_batch").apply(); }
        @JavascriptInterface public void newAlert(String key, String title, String text) { AlertReceiver.handle(MainActivity.this, key, title, text); }
    }
}
