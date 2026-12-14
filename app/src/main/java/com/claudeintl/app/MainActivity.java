package com.claudeintl.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Base64;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.graphics.Color;
import android.widget.FrameLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class MainActivity extends Activity {

    private static final int REQ_PICK_IMAGE = 1001;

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
        web.setBackgroundColor(Color.parseColor("#FFFFFF"));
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
                if (url == null) return false;
                return !url.startsWith("file://");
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
            if (value == null || !value.contains("true")) finish();
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_IMAGE && resultCode == RESULT_OK && data != null && bridge != null) {
            Uri uri = data.getData();
            if (uri != null) bridge.handlePickedImage(uri);
        }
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

    /** Native bridge: DeepSeek chat streaming + image picking. */
    public class AIBridge {

        private static final String ENDPOINT = "https://api.deepseek.com/chat/completions";
        private static final String API_KEY = "sk-9f27a5e8f37b47068239e9392f69313a";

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
                          final int maxTokens) {
            new Thread(() -> run(id, model, messagesJson, maxTokens)).start();
        }

        @JavascriptInterface
        public void pickImage(final String id) {
            activity.runOnUiThread(() -> {
                try {
                    Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                    intent.setType("image/*");
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    activity.startActivityForResult(
                            Intent.createChooser(intent, "Select image"), REQ_PICK_IMAGE);
                } catch (Exception e) {
                    emit("onImageError", id, "No image picker available");
                }
            });
        }

        void handlePickedImage(final Uri uri) {
            new Thread(() -> {
                try {
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    InputStream in = activity.getContentResolver().openInputStream(uri);
                    BitmapFactory.decodeStream(in, null, bounds);
                    if (in != null) in.close();

                    int max = 1280;
                    int sample = 1;
                    int longest = Math.max(bounds.outWidth, bounds.outHeight);
                    while (longest / sample > max * 2) sample *= 2;

                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inSampleSize = sample;
                    in = activity.getContentResolver().openInputStream(uri);
                    Bitmap bmp = BitmapFactory.decodeStream(in, null, opts);
                    if (in != null) in.close();
                    if (bmp == null) {
                        emit("onImageError", "picker", "Could not read that image");
                        return;
                    }

                    int w = bmp.getWidth(), h = bmp.getHeight();
                    if (Math.max(w, h) > max) {
                        float k = max / (float) Math.max(w, h);
                        Bitmap scaled = Bitmap.createScaledBitmap(bmp, Math.round(w * k), Math.round(h * k), true);
                        if (scaled != bmp) bmp.recycle();
                        bmp = scaled;
                    }

                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    bmp.compress(Bitmap.CompressFormat.JPEG, 85, out);
                    bmp.recycle();
                    String b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
                    emit("onImagePicked", "picker", "data:image/jpeg;base64," + b64);
                } catch (Exception e) {
                    emit("onImageError", "picker", "Could not read that image");
                } catch (OutOfMemoryError e) {
                    emit("onImageError", "picker", "Image is too large");
                }
            }).start();
        }

        private void run(String id, String model, String messagesJson, int maxTokens) {
            HttpURLConnection conn = null;
            try {
                JSONArray messages = new JSONArray(messagesJson);
                JSONObject body = new JSONObject();
                body.put("model", model);
                body.put("messages", messages);
                body.put("max_tokens", maxTokens);
                body.put("stream", true);

                conn = (HttpURLConnection) new URL(ENDPOINT).openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(180000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setRequestProperty("Accept", "text/event-stream");
                conn.setRequestProperty("Authorization", "Bearer " + API_KEY);
                conn.setRequestProperty("User-Agent", "Claude-Android/1.3");

                OutputStream os = conn.getOutputStream();
                os.write(body.toString().getBytes("UTF-8"));
                os.flush();
                os.close();

                live.put(id, conn);
                int code = conn.getResponseCode();

                if (code != 200) {
                    String detail = readAll(code >= 400 ? conn.getErrorStream() : conn.getInputStream());
                    if (code == 402) {
                        detail = "DeepSeek account balance is 0 \u2014 top up the account and try again.";
                    } else if (code == 401 || code == 403) {
                        detail = "This build could not authenticate with the AI service (HTTP " + code + ").";
                    } else if (code == 429) {
                        detail = "Too many requests \u2014 please wait a moment and try again.";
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
                            emit("onAIChunk", id, piece);
                        }
                    } catch (Exception parseError) {
                        // ignore keep-alive or partial frames
                    }
                }
                br.close();
                emit("onAIDone", id, "");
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

        private String trim(String s) {
            s = s.replace('\n', ' ').replace('\r', ' ').trim();
            return s.length() > 180 ? s.substring(0, 180) + "\u2026" : s;
        }

        private String readAll(InputStream in) {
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