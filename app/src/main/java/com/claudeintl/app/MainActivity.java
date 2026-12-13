package com.claudeintl.app;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.graphics.Color;
import android.os.Build;
import android.widget.FrameLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class MainActivity extends Activity {

    private WebView web;
    private AIBridge bridge;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Window w = getWindow();
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (Build.VERSION.SDK_INT >= 21) {
            w.setStatusBarColor(Color.WHITE);
            w.setNavigationBarColor(Color.WHITE);
        }
        if (Build.VERSION.SDK_INT >= 23) {
            View dv = w.getDecorView();
            dv.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }

        web = new WebView(this);
        web.setBackgroundColor(Color.WHITE);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setTextZoom(100);
        s.setLoadWithOverviewMode(false);
        s.setUseWideViewPort(false);
        s.setAllowFileAccess(true);
        if (Build.VERSION.SDK_INT >= 21) {
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        }

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                // keep everything inside the app shell
                if (url == null) return false;
                if (url.startsWith("file://")) return false;
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient());

        bridge = new AIBridge(this, web);
        web.addJavascriptInterface(bridge, "AndroidAI");

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.WHITE);
        root.addView(web, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);

        web.loadUrl("file:///android_asset/index.html");
    }

    @Override
    public void onBackPressed() {
        if (web == null) {
            super.onBackPressed();
            return;
        }
        web.evaluateJavascript("(window.appBack && window.appBack()) || 'false'", value -> {
            if (value == null || !value.contains("true")) {
                finish();
            }
        });
    }

    @Override
    protected void onDestroy() {
        if (bridge != null) bridge.cancelAll();
        if (web != null) {
            web.removeJavascriptInterface("AndroidAI");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    /** Native streaming client for the Claude API (no key entry inside the UI). */
    public static class AIBridge {

        private static final String ENDPOINT = "https://api.apibox.cc/v1/chat/completions";
        private static final String API_KEY = "sk-WFjgwjb84FzHp3d1XspFx2sHBYet5T7ujLhTZIB3RPqSrHDb";

        private final Activity activity;
        private final WebView view;
        private final Map<String, HttpURLConnection> live = new ConcurrentHashMap<>();

        AIBridge(Activity activity, WebView view) {
            this.activity = activity;
            this.view = view;
        }

        void cancelAll() {
            for (HttpURLConnection c : live.values()) {
                try { c.disconnect(); } catch (Exception ignored) { }
            }
            live.clear();
        }

        @JavascriptInterface
        public void abort(final String id) {
            HttpURLConnection c = live.remove(id);
            if (c != null) {
                try { c.disconnect(); } catch (Exception ignored) { }
            }
        }

        @JavascriptInterface
        public void start(final String id, final String model, final String messagesJson,
                          final int maxTokens, final String system) {
            final Thread t = new Thread(() -> run(id, model, messagesJson, maxTokens, system));
            t.start();
        }

        private void run(String id, String model, String messagesJson, int maxTokens, String system) {
            HttpURLConnection conn = null;
            boolean emitted = false;
            try {
                JSONArray messages = new JSONArray(messagesJson);
                if (system != null && system.length() > 0) {
                    JSONObject sysMsg = new JSONObject();
                    sysMsg.put("role", "system");
                    sysMsg.put("content", system);
                    messages.put(sysMsg); // last: takes precedence over relay defaults
                }
                JSONObject body = new JSONObject();
                body.put("model", model);
                body.put("messages", messages);
                body.put("max_tokens", maxTokens);
                body.put("stream", true);
                JSONObject thinking = new JSONObject();
                thinking.put("type", "disabled");
                body.put("thinking", thinking);

                conn = (HttpURLConnection) new URL(ENDPOINT).openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(180000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setRequestProperty("Accept", "text/event-stream");
                conn.setRequestProperty("Authorization", "Bearer " + API_KEY);
                conn.setRequestProperty("User-Agent", "Claude-Android/1.0");

                OutputStream os = conn.getOutputStream();
                os.write(body.toString().getBytes("UTF-8"));
                os.flush();
                os.close();

                live.put(id, conn);
                int code = conn.getResponseCode();

                if (code != 200) {
                    String detail = readAll(code >= 400 ? conn.getErrorStream() : conn.getInputStream());
                    if (code == 429) {
                        detail = "Too many requests right now \u2014 please wait about a minute and try again.";
                    } else if (code == 401 || code == 403) {
                        detail = "This build could not authenticate with the AI service (HTTP " + code + ").";
                    } else {
                        detail = "HTTP " + code + (detail.isEmpty() ? "" : " \u2014 " + trim(detail));
                    }
                    emit("onAIError", id, detail);
                    return;
                }

                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
                String line;
                while ((line = br.readLine()) != null) {
                    if (!line.startsWith("data:")) continue;
                    String payload = line.substring(5).trim();
                    if (payload.isEmpty()) continue;
                    if ("[DONE]".equals(payload)) break;
                    try {
                        JSONObject j = new JSONObject(payload);
                        JSONArray choices = j.optJSONArray("choices");
                        if (choices == null || choices.length() == 0) continue;
                        JSONObject delta = choices.getJSONObject(0).optJSONObject("delta");
                        if (delta == null) continue;
                        String piece = delta.optString("content", "");
                        if (piece != null && piece.length() > 0) {
                            emitted = true;
                            emit("onAIChunk", id, piece);
                        }
                    } catch (Exception parseError) {
                        // ignore keep-alive or partial frames
                    }
                }
                br.close();
                emit("onAIDone", id, emitted ? "" : "");
            } catch (Exception e) {
                String msg = e.getMessage();
                if (msg == null) msg = e.getClass().getSimpleName();
                emit("onAIError", id, msg);
            } finally {
                live.remove(id);
                if (conn != null) {
                    try { conn.disconnect(); } catch (Exception ignored) { }
                }
            }
        }

        private static String trim(String s) {
            s = s.replace('\n', ' ').replace('\r', ' ').trim();
            return s.length() > 180 ? s.substring(0, 180) + "\u2026" : s;
        }

        private static String readAll(InputStream in) {
            if (in == null) return "";
            try {
                BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String l;
                while ((l = br.readLine()) != null) sb.append(l);
                br.close();
                return sb.toString();
            } catch (Exception e) {
                return "";
            }
        }

        private void emit(final String fn, final String id, final String arg) {
            final String js = "window." + fn + "(" + JSONObject.quote(id) + "," + JSONObject.quote(arg) + ")";
            activity.runOnUiThread(() -> {
                if (view != null) {
                    try { view.evaluateJavascript(js, null); } catch (Exception ignored) { }
                }
            });
        }
    }
}