package com.phoneagent.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.SharedPreferences;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.widget.TextView;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public class MainActivity extends Activity {
    private static final String[][] AUTOSTART = {new String[]{"xiaomi,redmi,poco", "com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"}, new String[]{"honor", "com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"}, new String[]{"huawei,honor", "com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"}, new String[]{"huawei,honor", "com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"}, new String[]{"honor", "com.hihonor.systemmanager", "com.hihonor.systemmanager.mainscreen.MainScreenActivity"}, new String[]{"huawei,honor", "com.huawei.systemmanager", "com.huawei.systemmanager.mainscreen.MainScreenActivity"}, new String[]{"oppo,realme,oneplus", "com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"}, new String[]{"oppo,realme,oneplus", "com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"}, new String[]{"oppo,realme,oneplus", "com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity"}, new String[]{"oppo", "com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"}, new String[]{"oneplus", "com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"}, new String[]{"vivo,iqoo", "com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"}, new String[]{"vivo,iqoo", "com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"}, new String[]{"vivo,iqoo", "com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"}, new String[]{"tecno,infinix,itel,transsion", "com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"}, new String[]{"asus", "com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity"}, new String[]{"letv", "com.letv.android.letvsafe", "com.letv.android.letvsafe.AutobootManageActivity"}, new String[]{"nokia,hmd", "com.evenwell.powersaving.g3", "com.evenwell.powersaving.g3.exception.PowerSaverExceptionActivity"}, new String[]{"samsung", "com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"}, new String[]{"samsung", "com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"}};
    private Engine engine;
    private WebView web;

    @Override // android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        this.engine = Engine.get(this);
        try {
            this.web = Web.create(this, new Bridge(), "index.html", false);
            setContentView(this.web);
        } catch (Throwable th) {
            Engine.note("webview: " + th);
            TextView textView = new TextView(this);
            textView.setText("تعذّر تشغيل واجهة التطبيق لأن مكوّن WebView في الهاتف معطّل أو يُحدَّث الآن. حدّث «Android System WebView» من المتجر ثم افتح التطبيق من جديد.");
            textView.setGravity(17);
            textView.setPadding(48, 48, 48, 48);
            textView.setTextSize(16.0f);
            setContentView(textView);
        }
    }

    @Override // android.app.Activity
    protected void onResume() {
        super.onResume();
        this.engine.setChatVisible(true);
        this.engine.keepAlive("app opened");
        if (this.web != null) {
            this.web.evaluateJavascript("window.__paused=false; window.__refresh && window.__refresh()", null);
        }
    }

    @Override // android.app.Activity
    protected void onPause() {
        this.engine.setChatVisible(false);
        // stops the page's state polling while in the background (not pauseTimers(): that is process-wide
        // and would freeze the floating prompt's WebView too)
        if (this.web != null) {
            this.web.evaluateJavascript("window.__paused=true", null);
        }
        super.onPause();
    }

    @Override // android.app.Activity
    public void onRequestPermissionsResult(int i, String[] strArr, int[] iArr) {
        super.onRequestPermissionsResult(i, strArr, iArr);
        if (this.web != null) {
            this.web.evaluateJavascript("window.__refresh && window.__refresh()", null);
        }
    }

    @Override // android.app.Activity
    protected void onDestroy() {
        if (this.web != null) {
            this.web.removeJavascriptInterface("Native");
            this.web.destroy();
            this.web = null;
        }
        super.onDestroy();
    }

    @Override // android.app.Activity
    public void onBackPressed() {
        if (this.web != null) {
            this.web.evaluateJavascript("(window.__back && window.__back()) ? 1 : 0", new ValueCallback<String>() { // from class: com.phoneagent.app.MainActivity.1
                @Override // android.webkit.ValueCallback
                public void onReceiveValue(String str) {
                    if (!"1".equals(str)) {
                        MainActivity.this.moveTaskToBack(true);
                    }
                }
            });
        } else {
            moveTaskToBack(true);
        }
    }

    @Override // android.app.Activity
    protected void onActivityResult(int i, int i2, Intent intent) {
        String voiceResult;
        super.onActivityResult(i, i2, intent);
        if (i != 41 || (voiceResult = Web.voiceResult(i2, intent)) == null) {
            return;
        }
        Web.callJs(this.web, "onVoice", voiceResult);
    }

    /* After a reply given in the chat the task goes on: step aside like the prompt screen does, so the app the
       assistant works in is in front again (a confirmed tap is not then refused because this screen covers it). */
    boolean answered(boolean ok) {
        if (ok) {
            runOnUiThread(new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                    MainActivity.this.moveTaskToBack(true);
                }
            });
        }
        return ok;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (RuntimeException e) {
            Engine.note("open " + intent.getAction() + ": " + e);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public boolean openScreenOf(String str) {
        try {
            PackageInfo packageInfo = getPackageManager().getPackageInfo(str, 1);
            if (packageInfo.activities == null) {
                return false;
            }
            for (ActivityInfo activityInfo : packageInfo.activities) {
                if (activityInfo.exported && activityInfo.enabled && activityInfo.permission == null) {
                    try {
                        startActivity(new Intent().setClassName(str, activityInfo.name).addFlags(268435456));
                        Engine.note("opened " + activityInfo.name);
                        return true;
                    } catch (RuntimeException e) {
                        Engine.note("open " + activityInfo.name + ": " + e.getClass().getSimpleName());
                    }
                }
            }
            return false;
        } catch (Exception e2) {
            Engine.note("screens of " + str + ": " + e2.getClass().getSimpleName());
            return false;
        }
    }

    private final class Bridge {
        private Bridge() {
        }

        @JavascriptInterface
        public String state(int i) {
            return MainActivity.this.engine.state(i, MainActivity.this).toString();
        }

        @JavascriptInterface
        public String send(String str) {
            return MainActivity.this.engine.start(str, "chat");
        }

        @JavascriptInterface
        public void stop() {
            MainActivity.this.engine.stop();
        }

        @JavascriptInterface
        public void newChat() {
            MainActivity.this.engine.newChat();
        }

        @JavascriptInterface
        public void set(String str, String str2) {
            MainActivity.this.engine.prefs.setFromJson(str, str2);
        }

        @JavascriptInterface
        public void resetSettings() {
            MainActivity.this.engine.prefs.reset();
        }

        @JavascriptInterface
        public void saveKey(String str) {
            MainActivity.this.engine.saveKey(str);
        }

        @JavascriptInterface
        public String diagnostics() {
            return MainActivity.this.engine.diagnostics();
        }

        @JavascriptInterface
        public void selfTest() {
            MainActivity.this.engine.runSelfTest();
        }

        @JavascriptInterface
        public void clearCrash() {
            MainActivity.this.engine.prefs.saveCrash("");
        }

        @JavascriptInterface
        public void backgroundTest() {
            MainActivity.this.engine.runBackgroundTest();
        }

        @JavascriptInterface
        public void openAutostart() {
            MainActivity.this.runOnUiThread(new Runnable() { // from class: com.phoneagent.app.MainActivity.Bridge.1
                @Override // java.lang.Runnable
                public void run() {
                    String lowerCase = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.US);
                    for (String[] strArr : MainActivity.AUTOSTART) {
                        boolean z = false;
                        for (String str : strArr[0].split(",")) {
                            if (lowerCase.contains(str)) {
                                z = true;
                            }
                        }
                        if (z) {
                            try {
                                MainActivity.this.startActivity(new Intent().setComponent(new ComponentName(strArr[1], strArr[2])).addFlags(268435456));
                                Engine.note("autostart page opened: " + strArr[1]);
                                return;
                            } catch (RuntimeException e) {
                                Engine.note("autostart page " + strArr[2] + ": " + e.getClass().getSimpleName());
                            }
                        }
                    }
                    MainActivity.this.open(new Intent("android.settings.APPLICATION_DETAILS_SETTINGS", Uri.parse("package:" + MainActivity.this.getPackageName())));
                }
            });
        }

        @JavascriptInterface
        public void openDuraSpeed() {
            MainActivity.this.runOnUiThread(new Runnable() { // from class: com.phoneagent.app.MainActivity.Bridge.2
                @Override // java.lang.Runnable
                public void run() {
                    if (!MainActivity.this.openScreenOf("com.mediatek.duraspeed")) {
                        MainActivity.this.open(new Intent("android.settings.SETTINGS"));
                    }
                }
            });
        }

        @JavascriptInterface
        public void openAccessibility() {
            MainActivity.this.runOnUiThread(new Runnable() { // from class: com.phoneagent.app.MainActivity.Bridge.3
                @Override // java.lang.Runnable
                public void run() {
                    MainActivity.this.open(new Intent("android.settings.ACCESSIBILITY_SETTINGS"));
                }
            });
        }

        @JavascriptInterface
        public void openAppInfo() {
            MainActivity.this.runOnUiThread(new Runnable() { // from class: com.phoneagent.app.MainActivity.Bridge.4
                @Override // java.lang.Runnable
                public void run() {
                    MainActivity.this.open(new Intent("android.settings.APPLICATION_DETAILS_SETTINGS", Uri.parse("package:" + MainActivity.this.getPackageName())));
                }
            });
        }

        @JavascriptInterface
        public void openBackgroundStart() {
            MainActivity.this.runOnUiThread(new Runnable() { // from class: com.phoneagent.app.MainActivity.Bridge.5
                @Override // java.lang.Runnable
                public void run() {
                    String packageName = MainActivity.this.getPackageName();
                    String lowerCase = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.US);
                    if (lowerCase.contains("xiaomi") || lowerCase.contains("redmi") || lowerCase.contains("poco")) {
                        try {
                            MainActivity.this.startActivity(new Intent("miui.intent.action.APP_PERM_EDITOR").setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity").putExtra("extra_pkgname", packageName));
                            return;
                        } catch (RuntimeException e) {
                            Engine.note("miui permissions page: " + e);
                        }
                    }
                    MainActivity.this.open(new Intent("android.settings.APPLICATION_DETAILS_SETTINGS", Uri.parse("package:" + packageName)));
                }
            });
        }

        @JavascriptInterface
        public void requestNotifications() {
            MainActivity.this.runOnUiThread(new Runnable() { // from class: com.phoneagent.app.MainActivity.Bridge.6
                @Override // java.lang.Runnable
                public void run() {
                    Intent settings = new Intent("android.settings.APP_NOTIFICATION_SETTINGS").putExtra("android.provider.extra.APP_PACKAGE", MainActivity.this.getPackageName());
                    if (Build.VERSION.SDK_INT < 33 || Engine.notificationsAllowed(MainActivity.this)) {
                        MainActivity.this.open(settings);
                        return;
                    }
                    try {
                        // remembered across launches: after a permanent denial the system shows no dialog,
                        // so the first tap must already go to the settings page
                        SharedPreferences sp = MainActivity.this.getSharedPreferences("ui", 0);
                        boolean ever = sp.getBoolean("notifAsked", false);
                        if (!ever || MainActivity.this.shouldShowRequestPermissionRationale("android.permission.POST_NOTIFICATIONS")) {
                            sp.edit().putBoolean("notifAsked", true).apply();
                            MainActivity.this.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7);
                            return;
                        }
                    } catch (RuntimeException e) {
                        Engine.note("notification permission: " + e);
                    }
                    MainActivity.this.open(settings);
                }
            });
        }

        @JavascriptInterface
        public void openBattery() {
            MainActivity.this.runOnUiThread(new Runnable() { // from class: com.phoneagent.app.MainActivity.Bridge.7
                @Override // java.lang.Runnable
                public void run() {
                    try {
                        MainActivity.this.startActivity(new Intent("android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", Uri.parse("package:" + MainActivity.this.getPackageName())));
                    } catch (RuntimeException e) {
                        MainActivity.this.open(new Intent("android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS"));
                    }
                }
            });
        }

        @JavascriptInterface
        public void voice() {
            MainActivity.this.runOnUiThread(new Runnable() { // from class: com.phoneagent.app.MainActivity.Bridge.8
                @Override // java.lang.Runnable
                public void run() {
                    // nothing to track here: a voice result that never comes leaves nothing waiting
                    Web.startVoice(MainActivity.this, MainActivity.this.engine);
                }
            });
        }

        @JavascriptInterface
        public boolean hasVoice() {
            return Web.hasRecognizer(MainActivity.this);
        }

        /** Answers the assistant's open question (kind "ask") from the chat. False when nothing is waiting. */
        @JavascriptInterface
        public boolean answer(String str) {
            String t = str == null ? "" : str.trim();
            if (t.length() == 0 || !"asking".equals(MainActivity.this.engine.hub.status())) {
                return false;
            }
            JSONObject q = MainActivity.this.engine.hub.question();
            if (q != null && !"ask".equals(q.optString("kind", "ask"))) {
                return false;
            }
            return MainActivity.this.answered(MainActivity.this.engine.answer(t, t));
        }

        /** Answers the assistant's yes/no confirmation from the chat. */
        @JavascriptInterface
        public boolean confirmAnswer(boolean yes) {
            JSONObject q = MainActivity.this.engine.hub.question();
            if (q == null || !"confirm".equals(q.optString("kind", ""))) {
                return false;
            }
            return MainActivity.this.answered(MainActivity.this.engine.answer(yes ? "yes" : "no", yes ? "نعم" : "لا"));
        }

        @JavascriptInterface
        public void openKeyPage() {
            MainActivity.this.runOnUiThread(new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                    MainActivity.this.open(new Intent("android.intent.action.VIEW", Uri.parse("https://console.anthropic.com/settings/keys")));
                }
            });
        }

        @JavascriptInterface
        public String apps() {
            JSONArray jSONArray = new JSONArray();
            try {
                for (String[] strArr : AgentService.launchable(MainActivity.this)) {
                    jSONArray.put(new JSONObject().put("label", strArr[0]).put("pkg", strArr[1]));
                }
            } catch (JSONException e) {
                Engine.note("apps: " + e);
            }
            return jSONArray.toString();
        }

        @JavascriptInterface
        public void copy(final String str) {
            MainActivity.this.runOnUiThread(new Runnable() { // from class: com.phoneagent.app.MainActivity.Bridge.9
                @Override // java.lang.Runnable
                public void run() {
                    ClipboardManager clipboardManager = (ClipboardManager) MainActivity.this.getSystemService("clipboard");
                    if (clipboardManager != null) {
                        clipboardManager.setPrimaryClip(ClipData.newPlainText("Phone Agent", str == null ? "" : str));
                    }
                }
            });
        }

        @JavascriptInterface
        public void bars(final boolean z) {
            MainActivity.this.runOnUiThread(new Runnable() { // from class: com.phoneagent.app.MainActivity.Bridge.10
                @Override // java.lang.Runnable
                public void run() {
                    int parseColor = Color.parseColor(z ? "#0C1220" : "#F3F5F9");
                    MainActivity.this.getWindow().setStatusBarColor(parseColor);
                    MainActivity.this.getWindow().setNavigationBarColor(parseColor);
                    MainActivity.this.getWindow().getDecorView().setBackgroundColor(parseColor);
                    MainActivity.this.getWindow().getDecorView().setSystemUiVisibility(z ? 0 : 8208);
                }
            });
        }

        /** Away auto-reply state for the settings screen, as JSON. Empty text when it cannot be read. */
        @JavascriptInterface
        public String autoReplyState() {
            try {
                return MainActivity.this.engine.autoReplyState();
            } catch (RuntimeException e) {
                Engine.note("auto-reply state: " + e);
                return "";
            }
        }

        /** Turns the away auto-reply on or off. The engine keeps the scheduler and the saved setting in step. */
        @JavascriptInterface
        public void setAutoReply(boolean on) {
            try {
                MainActivity.this.engine.setAutoReply(on);
            } catch (RuntimeException e) {
                Engine.note("auto-reply on/off: " + e);
            }
        }

        /** Pauses the away auto-reply for the given minutes; zero or less resumes it. */
        @JavascriptInterface
        public void pauseAutoReply(int minutes) {
            try {
                MainActivity.this.engine.pauseAutoReply(minutes);
            } catch (RuntimeException e) {
                Engine.note("auto-reply pause: " + e);
            }
        }
    }
}
