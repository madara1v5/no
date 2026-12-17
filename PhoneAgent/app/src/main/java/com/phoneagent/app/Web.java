package com.phoneagent.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import org.json.JSONObject;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
final class Web {
    private static final String HOST = "phoneagent.local";
    static final int VOICE_REQUEST = 41;

    private Web() {
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static String mime(String str) {
        return str.endsWith(".html") ? "text/html" : str.endsWith(".css") ? "text/css" : str.endsWith(".js") ? "application/javascript" : str.endsWith(".ttf") ? "font/ttf" : str.endsWith(".svg") ? "image/svg+xml" : str.endsWith(".png") ? "image/png" : "text/plain";
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static WebResourceResponse missing() {
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", new HashMap(), new ByteArrayInputStream(new byte[0]));
    }

    static WebView create(final Activity activity, Object obj, String str, boolean z) {
        WebView webView = new WebView(activity);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        webView.setOverScrollMode(2);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        if (z) {
            webView.setBackgroundColor(0);
        }
        webView.setWebViewClient(new WebViewClient() { // from class: com.phoneagent.app.Web.1
            @Override // android.webkit.WebViewClient
            public WebResourceResponse shouldInterceptRequest(WebView webView2, WebResourceRequest webResourceRequest) {
                Uri url = webResourceRequest.getUrl();
                String path = url.getPath();
                if (!Web.HOST.equals(url.getHost()) || path == null || path.contains("..") || !path.startsWith("/ui/")) {
                    return Web.missing();
                }
                try {
                    InputStream open = activity.getAssets().open(path.substring(1));
                    String mime = Web.mime(path);
                    boolean z2 = mime.startsWith("text/") || mime.endsWith("javascript");
                    HashMap hashMap = new HashMap();
                    hashMap.put("Cache-Control", "no-cache");
                    return new WebResourceResponse(mime, z2 ? "utf-8" : null, 200, "OK", hashMap, open);
                } catch (IOException e) {
                    return Web.missing();
                }
            }

            @Override // android.webkit.WebViewClient
            public boolean shouldOverrideUrlLoading(WebView webView2, WebResourceRequest webResourceRequest) {
                return !Web.HOST.equals(webResourceRequest.getUrl().getHost());
            }
        });
        webView.addJavascriptInterface(obj, "Native");
        webView.loadUrl("https://phoneagent.local/ui/" + str);
        return webView;
    }

    static void callJs(WebView webView, String str, String str2) {
        if (webView != null) {
            if (str2 == null) {
                str2 = "";
            }
            webView.evaluateJavascript("window." + str + " && window." + str + "(" + JSONObject.quote(str2) + ")", null);
        }
    }

    /** True when some app on the phone answers RECOGNIZE_SPEECH (many Honor/Huawei phones have none). */
    static boolean hasRecognizer(Context context) {
        try {
            return !context.getPackageManager().queryIntentActivities(new Intent("android.speech.action.RECOGNIZE_SPEECH"), 0).isEmpty();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Opens the speech recognizer. Returns false when it could not be opened (nothing will come back). */
    static boolean startVoice(Activity activity, Engine engine) {
        Intent intent = new Intent("android.speech.action.RECOGNIZE_SPEECH");
        intent.putExtra("android.speech.extra.LANGUAGE_MODEL", "free_form");
        String text = engine.prefs.text("voiceLang");
        if ("ar".equals(text)) {
            intent.putExtra("android.speech.extra.LANGUAGE", "ar");
        } else if ("en".equals(text)) {
            intent.putExtra("android.speech.extra.LANGUAGE", "en-US");
        }
        try {
            activity.startActivityForResult(intent, VOICE_REQUEST);
            return true;
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, "لا يوجد في الهاتف تطبيق للتعرّف على الصوت. استخدم زر الميكروفون في لوحة المفاتيح.", 1).show();
            return false;
        } catch (RuntimeException e2) {
            Engine.note("voice: " + e2);
            return false;
        }
    }

    static String voiceResult(int i, Intent intent) {
        ArrayList<String> stringArrayListExtra;
        if (i != -1 || intent == null || (stringArrayListExtra = intent.getStringArrayListExtra("android.speech.extra.RESULTS")) == null || stringArrayListExtra.isEmpty()) {
            return null;
        }
        return stringArrayListExtra.get(0);
    }
}
