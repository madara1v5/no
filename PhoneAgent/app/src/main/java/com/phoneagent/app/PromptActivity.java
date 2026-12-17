package com.phoneagent.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.inputmethod.InputMethodManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.Toast;
import org.json.JSONException;
import org.json.JSONObject;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public class PromptActivity extends Activity {
    private boolean delivered;
    private Engine engine;
    private boolean voiceOpen;
    private WebView web;
    private String mode = "command";
    private String text = "";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable watch = new Runnable() { // from class: com.phoneagent.app.PromptActivity.1
        @Override // java.lang.Runnable
        public void run() {
            if (!PromptActivity.this.isFinishing()) {
                if ("command".equals(PromptActivity.this.mode) || "asking".equals(PromptActivity.this.engine.hub.status())) {
                    PromptActivity.this.main.postDelayed(this, 500L);
                } else {
                    PromptActivity.this.delivered = true;
                    PromptActivity.this.finish();
                }
            }
        }
    };

    @Override // android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        this.engine = Engine.get(this);
        read(getIntent());
        build();
        this.main.postDelayed(this.watch, 500L);
    }

    @Override // android.app.Activity
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        read(intent);
        if (this.web == null) {
            build();
        } else {
            this.web.reload();
        }
    }

    @Override // android.app.Activity
    protected void onResume() {
        super.onResume();
        this.engine.promptShown();
    }

    private void read(Intent intent) {
        String stringExtra = intent == null ? null : intent.getStringExtra("mode");
        String stringExtra2 = intent != null ? intent.getStringExtra("text") : null;
        if (!"ask".equals(stringExtra) && !"confirm".equals(stringExtra)) {
            stringExtra = "command";
        }
        this.mode = stringExtra;
        if (stringExtra2 == null) {
            stringExtra2 = "";
        }
        this.text = stringExtra2;
        this.delivered = false;
        if (!"command".equals(this.mode) && !"asking".equals(this.engine.hub.status())) {
            this.delivered = true;
            finish();
        }
    }

    private void build() {
        if (!isFinishing()) {
            try {
                this.web = Web.create(this, new Bridge(), "prompt.html", true);
                setContentView(this.web);
            } catch (Throwable th) {
                Engine.note("prompt webview: " + th);
                dismiss();
                finish();
            }
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void dismiss() {
        if (!this.delivered) {
            this.delivered = true;
            if (!"confirm".equals(this.mode)) {
                if ("ask".equals(this.mode)) {
                    this.engine.answer("", "أُغلق السؤال دون رد");
                    return;
                }
                return;
            }
            this.engine.answer("no", "لا");
        }
    }

    @Override // android.app.Activity
    public void onBackPressed() {
        dismiss();
        finish();
    }

    @Override // android.app.Activity
    protected void onStop() {
        super.onStop();
        if (!this.voiceOpen && !isChangingConfigurations() && !isFinishing()) {
            if ("ask".equals(this.mode)) {
                // leaving to look something up (e.g. a code in Messages) is not an answer: the question
                // stays open and can be answered from the chat
                this.delivered = true;
            } else {
                dismiss();
            }
            finish();
        }
    }

    @Override // android.app.Activity
    protected void onDestroy() {
        this.main.removeCallbacks(this.watch);
        if (!isChangingConfigurations()) {
            dismiss();
        }
        if (this.web != null) {
            this.web.removeJavascriptInterface("Native");
            this.web.destroy();
            this.web = null;
        }
        super.onDestroy();
    }

    @Override // android.app.Activity
    protected void onActivityResult(int i, int i2, Intent intent) {
        super.onActivityResult(i, i2, intent);
        if (i == 41) {
            this.voiceOpen = false;
            String voiceResult = Web.voiceResult(i2, intent);
            if (voiceResult != null) {
                Web.callJs(this.web, "onVoice", voiceResult);
            }
        }
    }

    private final class Bridge {
        private Bridge() {
        }

        @JavascriptInterface
        public String init() {
            String str;
            JSONObject jSONObject = new JSONObject();
            try {
                JSONObject jSONObject2 = PromptActivity.this.engine.settingsForUi();
                boolean z = AgentService.get() != null;
                boolean z2 = PromptActivity.this.engine.prefs.config().apiKey.length() > 0;
                if (!z) {
                    str = Engine.serviceEnabled(PromptActivity.this) ? "خدمة إمكانية الوصول مفعّلة لكنها لا تعمل. أطفئها ثم شغّلها من إعدادات الهاتف." : "خدمة إمكانية الوصول متوقفة. فعّلها من التطبيق.";
                } else if (z2) {
                    str = PromptActivity.this.engine.busy() ? "المساعد مشغول بمهمة أخرى. انتظر انتهاءها أو أوقفها من الشريط أعلى الشاشة." : "";
                } else {
                    str = "لم يُضف مفتاح Claude API بعد. أضفه من التطبيق.";
                }
                jSONObject.put("mode", PromptActivity.this.mode).put("text", PromptActivity.this.text).put("settings", jSONObject2).put("systemDark", (PromptActivity.this.getResources().getConfiguration().uiMode & 48) == 32).put("ready", str.length() == 0).put("problem", str).put("voice", Web.hasRecognizer(PromptActivity.this));
            } catch (JSONException e) {
                Engine.note("prompt init: " + e);
            }
            return jSONObject.toString();
        }

        @JavascriptInterface
        public void submit(final String str) {
            PromptActivity.this.runOnUiThread(new Runnable() { // from class: com.phoneagent.app.PromptActivity.Bridge.1
                @Override // java.lang.Runnable
                public void run() {
                    if (!PromptActivity.this.delivered) {
                        String trim = str == null ? "" : str.trim();
                        if ("confirm".equals(PromptActivity.this.mode)) {
                            PromptActivity.this.delivered = true;
                            boolean equals = "yes".equals(trim);
                            PromptActivity.this.engine.answer(equals ? "yes" : "no", equals ? "نعم" : "لا");
                        } else if ("ask".equals(PromptActivity.this.mode)) {
                            if (trim.length() != 0) {
                                PromptActivity.this.delivered = true;
                                PromptActivity.this.engine.answer(trim, trim);
                            } else {
                                return;
                            }
                        } else if (trim.length() != 0) {
                            PromptActivity.this.delivered = true;
                            String start = PromptActivity.this.engine.start(trim, "bubble");
                            if (start.length() > 0) {
                                Toast.makeText(PromptActivity.this, start, 1).show();
                            }
                        } else {
                            return;
                        }
                        PromptActivity.this.finish();
                    }
                }
            });
        }

        @JavascriptInterface
        public void cancel() {
            PromptActivity.this.runOnUiThread(new Runnable() { // from class: com.phoneagent.app.PromptActivity.Bridge.2
                @Override // java.lang.Runnable
                public void run() {
                    PromptActivity.this.dismiss();
                    PromptActivity.this.finish();
                }
            });
        }

        @JavascriptInterface
        public void stopTask() {
            PromptActivity.this.runOnUiThread(new Runnable() { // from class: com.phoneagent.app.PromptActivity.Bridge.3
                @Override // java.lang.Runnable
                public void run() {
                    PromptActivity.this.delivered = true;
                    PromptActivity.this.engine.stop();
                    PromptActivity.this.finish();
                }
            });
        }

        @JavascriptInterface
        public void openApp() {
            PromptActivity.this.runOnUiThread(new Runnable() { // from class: com.phoneagent.app.PromptActivity.Bridge.4
                @Override // java.lang.Runnable
                public void run() {
                    if ("ask".equals(PromptActivity.this.mode)) {
                        PromptActivity.this.delivered = true;
                    } else {
                        PromptActivity.this.dismiss();
                    }
                    PromptActivity.this.engine.openChat();
                    PromptActivity.this.finish();
                }
            });
        }

        @JavascriptInterface
        public void keyboard() {
            PromptActivity.this.runOnUiThread(new Runnable() { // from class: com.phoneagent.app.PromptActivity.Bridge.5
                @Override // java.lang.Runnable
                public void run() {
                    try {
                        if (PromptActivity.this.web != null) {
                            PromptActivity.this.web.requestFocus();
                            InputMethodManager inputMethodManager = (InputMethodManager) PromptActivity.this.getSystemService("input_method");
                            if (inputMethodManager != null) {
                                inputMethodManager.showSoftInput(PromptActivity.this.web, 1);
                            }
                        }
                    } catch (RuntimeException e) {
                        Engine.note("keyboard: " + e);
                    }
                }
            });
        }

        @JavascriptInterface
        public void voice() {
            PromptActivity.this.runOnUiThread(new Runnable() { // from class: com.phoneagent.app.PromptActivity.Bridge.6
                @Override // java.lang.Runnable
                public void run() {
                    PromptActivity.this.voiceOpen = true;
                    PromptActivity.this.voiceOpen = Web.startVoice(PromptActivity.this, PromptActivity.this.engine);
                }
            });
        }
    }
}
