package io.github.babakumanda;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONException;
import org.json.JSONObject;
import static io.github.babakumanda.Replies.error;
import static io.github.babakumanda.Replies.success;

public final class MainActivity extends Activity {
    private static final String PAGE = "https://salon.invalid/remote";
    private static final Pattern LINK = Pattern.compile("(?i)https?://[^\\s<>\\x00-\\x1f]+");
    private static final int PORT = 8787;

    // Commands are ordered. A change of selection or leaving the foreground
    // invalidates queued work, including delayed send and YouTube operations.
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(16));
    private volatile long generation;
    private volatile long receiverEpoch;
    private volatile boolean foreground;
    private volatile String selected = "";
    private SharedPreferences preferences;
    private WebView view;
    private boolean ready;
    private String shared = "";
    private String receiverPage;
    private byte[] remotePage;
    private String remotePolicy;

    // These fields are only accessed on the serial worker.
    private long verifiedGeneration = -1;
    private WifiLink route;
    private Television tv;

    private final Object receiverLock = new Object();
    private LinkServer server;
    private String transferId, outcome;

    private byte[] loadAsset(String name) throws IOException {
        try (InputStream in = getAssets().open(name);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) != -1;) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }

    @SuppressWarnings("deprecation") // Edge-to-edge support from API 30 through 34.
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        preferences = getSharedPreferences("remote", MODE_PRIVATE);
        selected = preferences.getString("tv", "");
        try {
            receiverPage = new String(loadAsset("Receiver.html"), StandardCharsets.UTF_8);
            remotePage = loadAsset("Kumanda.html");
            remotePolicy = PagePolicy.forAsset(remotePage);
        } catch (IOException missingAsset) {
            finish();
            return;
        }
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xff0c1220);
        view = new WebView(this);
        view.setBackgroundColor(0xff0c1220);
        root.addView(view, new FrameLayout.LayoutParams(-1, -1));
        if (Build.VERSION.SDK_INT >= 30) {
            if (Build.VERSION.SDK_INT < 35) getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(root);
        configureWebView();
        takeIntent(getIntent());
        view.loadUrl(PAGE);
    }

    @SuppressWarnings("deprecation")
    private void configureWebView() {
        WebSettings settings = view.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setGeolocationEnabled(false);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        // Do not include a shared URL or IP field in the activity saved-state bundle.
        view.setSaveEnabled(false);
        view.setSaveFromParentEnabled(false);
        view.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        CookieManager.getInstance().setAcceptCookie(false);
        // The bridge is exposed exclusively to a bundled page. No navigation,
        // subframes, network subresources or third-party scripts are required.
        view.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                if (r.isForMainFrame() && "GET".equals(r.getMethod()) && PAGE.equals(r.getUrl().toString())) {
                    return new WebResourceResponse("text/html", "utf-8", 200, "OK",
                            Collections.singletonMap("Content-Security-Policy", remotePolicy),
                            new ByteArrayInputStream(remotePage));
                }
                return new WebResourceResponse("text/plain", "utf-8", 403, "Blocked",
                        null, new ByteArrayInputStream(new byte[0]));
            }
            @Override public void onPageFinished(WebView v, String url) {
                ready = PAGE.equals(url);
                if (ready) deliverShare();
            }
        });
        view.addJavascriptInterface(new Bridge(), "SalonPhone");
    }

    // A shared intent only pre-fills the app. The user must review and send the URL.
    private void takeIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())
                || !"text/plain".equals(intent.getType())) return;
        setIntent(new Intent());
        shared = "";
        CharSequence text;
        try {
            text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        } catch (RuntimeException malformedExtra) {
            return;
        }
        if (text == null || text.length() > 16384) return;
        Matcher matcher = LINK.matcher(text.toString());
        if (matcher.find() && matcher.group().length() <= 1600) {
            shared = matcher.group();
            deliverShare();
        }
    }

    private void deliverShare() {
        if (!shared.isEmpty() && ready && trusted()) {
            view.evaluateJavascript("window.incomingLink(" + quote(shared) + ")", null);
            shared = "";
        }
    }

    private boolean trusted() {
        return foreground && view != null && PAGE.equals(view.getUrl());
    }

    private static String quote(String value) {
        return JSONObject.quote(value).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        takeIntent(intent);
    }

    @Override protected void onStart() {
        super.onStart();
        foreground = true;
    }

    @Override protected void onResume() {
        super.onResume();
        if (view != null) view.onResume();
        if (ready && trusted()) view.evaluateJavascript("window.phoneResume()", null);
        deliverShare();
    }

    @Override protected void onPause() {
        if (view != null) view.onPause();
        super.onPause();
    }

    @Override protected void onStop() {
        foreground = false;
        invalidate();
        super.onStop();
    }

    @Override protected void onDestroy() {
        foreground = false;
        ready = false;
        invalidate();
        worker.shutdownNow();
        if (view != null) {
            view.removeJavascriptInterface("SalonPhone");
            view.destroy();
            view = null;
        }
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (!ready || !trusted()) {
            super.onBackPressed();
            return;
        }
        view.evaluateJavascript("window.salonBack()", value -> {
            if (!"true".equals(value) && !isFinishing()) finish();
        });
    }

    private void invalidate() {
        synchronized (receiverLock) {
            generation++;
            stopReceiver();
        }
    }

    private boolean current(long token) {
        return foreground && generation == token;
    }

    private void stopReceiver() {
        synchronized (receiverLock) {
            if (server != null) {
                if (transferId != null && outcome == null) {
                    outcome = server.status(transferId);
                    if ("waiting".equals(outcome)) outcome = "interrupted";
                }
                server.close();
                server = null;
            }
        }
    }

    private JSONObject transferStatus(String id) throws JSONException {
        synchronized (receiverLock) {
            String state = "expired";
            if (id.equals(transferId)) {
                if (outcome != null) state = outcome;
                else if (server != null) state = server.status(id);
            }
            return success().put("state", state);
        }
    }

    private JSONObject receiver(JSONObject msg, boolean send, long token, long epoch) throws Exception {
        if (epoch != receiverEpoch) return error("offline");
        tv.checkSession();
        String url = send ? tv.publicUrl(msg.optString("url", ""), "web") : null;
        final String target = selected;
        final WifiLink link = route;
        if (!link.accepts(target)) return error("wifi");
        synchronized (receiverLock) {
            if (!current(token) || epoch != receiverEpoch) return error("offline");
            if (server == null || !server.isListening()) {
                stopReceiver();
                LinkServer start = new LinkServer(link.local, target, PORT, receiverPage,
                        msg.optString("lang", "en"), () -> current(token) && epoch == receiverEpoch && link.accepts(target));
                start.start();
                server = start;
            }
            JSONObject result = success().put("address", "http://" + link.local + ":" + PORT + "/");
            if (url != null) {
                transferId = server.enqueue(url, URI.create(url).getRawAuthority());
                outcome = null;
                result.put("id", transferId);
            }
            return result;
        }
    }

    private JSONObject work(JSONObject msg, long token, long epoch) throws Exception {
        String op = msg.optString("action", "");
        if (!current(token)) return error("offline");
        if ("config".equals(op)) return success().put("ip", selected);
        if ("forget".equals(op) || "stopListening".equals(op)) return success();
        if ("status".equals(op)) return transferStatus(msg.optString("id", ""));
        if ("discover".equals(op)) {
            try {
                WifiLink wifi = WifiLink.current(this);
                return success().put("devices", Discovery.find(this, wifi.local, wifi.prefix));
            } catch (IOException unavailable) {
                return error("wifi");
            }
        }
        boolean connecting = "connect".equals(op);
        String ip = connecting ? msg.optString("ip", "") : selected;
        if (!Discovery.isPrivate(ip)) return error("invalid");
        if (connecting || verifiedGeneration != token) {
            WifiLink wifi;
            try {
                wifi = WifiLink.current(this);
            } catch (IOException unavailable) {
                return error("wifi");
            }
            if (!wifi.accepts(ip)) return error("invalid");
            Television candidate = new Television(ip, wifi, () -> current(token));
            String software = candidate.verify();
            synchronized (receiverLock) {
                if (!current(token)) return error("offline");
                route = wifi;
                tv = candidate;
                verifiedGeneration = token;
                if (connecting) {
                    selected = ip;
                    preferences.edit().putString("tv", ip).apply();
                    return success().put("ip", ip).put("softwareversion", software);
                }
            }
        }
        if (!route.accepts(ip)) {
            stopReceiver();
            return error("wifi");
        }
        if ("listen".equals(op) || "web".equals(op))
            return receiver(msg, "web".equals(op), token, epoch);
        return tv.action(msg);
    }

    private void callback(int n, JSONObject response) {
        runOnUiThread(() -> {
            if (view != null && PAGE.equals(view.getUrl())) {
                view.evaluateJavascript("window.replyToPhone(" + n + "," + quote(response.toString()) + ")", null);
            }
        });
    }

    private void dispatch(int n, JSONObject msg) {
        if (!trusted()) return;
        String op = msg.optString("action", "");
        if ("connect".equals(op) || "forget".equals(op)) {
            invalidate();
            // Retain the approved address when the same TV is temporarily powered off.
            if ("forget".equals(op) || !selected.equals(msg.optString("ip", ""))) {
                selected = "";
                preferences.edit().remove("tv").apply();
            }
        } else if ("stopListening".equals(op)) {
            // Cancel queued web work, including a DNS query already in progress.
            synchronized (receiverLock) {
                receiverEpoch++;
                stopReceiver();
            }
        }
        final long token = generation;
        final long epoch = receiverEpoch;
        try {
            worker.execute(() -> {
                JSONObject response;
                try {
                    response = work(msg, token, epoch);
                } catch (UnsupportedOperationException | JSONException incompatible) {
                    response = error("unsupported");
                } catch (IllegalArgumentException badUrl) {
                    response = error("url");
                } catch (IOException io) {
                    response = error("offline");
                } catch (Exception unknown) {
                    response = error("failed");
                }
                boolean cancelled = ("web".equals(op) || "listen".equals(op)) && epoch != receiverEpoch;
                callback(n, current(token) && !cancelled ? response : error("offline"));
            });
        } catch (RejectedExecutionException busy) {
            callback(n, error("busy"));
        }
    }

    public final class Bridge {
        @JavascriptInterface public void request(int n, String json) {
            if (n < 1 || json == null || json.length() > 4096) return;
            try {
                JSONObject msg = new JSONObject(json);
                runOnUiThread(() -> dispatch(n, msg));
            } catch (JSONException invalid) {
                callback(n, error("invalid"));
            }
        }
    }
}
