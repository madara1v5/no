package com.phoneagent.app;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import com.phoneagent.app.Prefs;
import com.phoneagent.app.core.Agent;
import com.phoneagent.app.core.ClaudeClient;
import com.phoneagent.app.core.Config;
import com.phoneagent.app.core.CustomerStore;
import com.phoneagent.app.core.Device;
import com.phoneagent.app.core.Host;
import com.phoneagent.app.core.Hub;
import com.phoneagent.app.core.ReplyBudget;
import com.phoneagent.app.core.ReplySink;
import com.phoneagent.app.core.Screen;
import com.phoneagent.app.core.UiNode;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public final class Engine implements Host {
    static final String DURASPEED = "com.mediatek.duraspeed";
    private static final List<String> NOTES = new ArrayList();
    private static final String SETUP = "اضغط «إعداد» أعلى المحادثة ونفّذ خطوات «العمل في الخلفية»، ثم أعد الأمر.";
    public static final String VERSION = "2.4";
    private static volatile Engine instance;
    private final Agent agent;
    private final Context app;
    private volatile JSONObject bgTest;
    private volatile int chatSeq;
    private volatile boolean chatVisible;
    private Boolean duraSpeed;
    private volatile long frozen;
    public final Prefs prefs;
    private long savedAt;
    private volatile boolean tasking;
    private boolean toldTouch;
    private volatile boolean uiBlocked;
    private PowerManager.WakeLock wake;
    private Thread worker;
    public final Hub hub = new Hub();
    private final ClaudeClient client = new ClaudeClient();
    private volatile JSONObject keyTest = keyState("idle", "");
    private volatile JSONObject selfTest = keyState("idle", "");
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicInteger promptSeq = new AtomicInteger();
    private volatile int promptSeen = -1;
    private volatile int lockedPrompt;

    /** The task text of an automatic reply run. */
    private static final String AUTO_TASK = "Reply to the customers on Messenger now, following your reply rules.";
    private static final long AUTO_FIRST_MS = 1500L;
    private static final int AUTO_LOG_MAX = 100;
    private static final int AUTO_STATE_LOG = 30;
    private static final long AUTO_DEFAULT_MS = 5 * 60000L;

    /** Guards replyBudget, replyLog, autoLastRunMs and autoLastSummary. */
    private final Object replyLock = new Object();
    private final FileCustomerStore customers;
    private ReplyBudget replyBudget;
    /** Newest first, at most AUTO_LOG_MAX entries of {"t","kind","customer","text"}. */
    private JSONArray replyLog;
    private long autoLastRunMs;
    private String autoLastSummary = "";
    /** The thread of the latest automatic reply run; it is also the worker while it runs. */
    private volatile Thread autoThread;
    /** Set by stopAuto; read by the automatic run through stopped(). */
    private volatile boolean autoStop;
    private volatile String autoStopReason;
    /** Main thread only: the reason of the last skipped run, logged once until a run starts. */
    private String autoSkipped;
    /** Main thread only: whether a tick of the scheduler is pending. */
    private boolean autoPending;
    private final Runnable autoTicker = new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
            onAutoTick();
        }
    };

    public static Engine get(Context context) {
        Engine engine = instance;
        if (engine == null) {
            synchronized (Engine.class) {
                engine = instance;
                if (engine == null) {
                    engine = new Engine(context.getApplicationContext());
                    instance = engine;
                }
            }
        }
        return engine;
    }

    public static void note(String str) {
        if (str != null) {
            if (str.length() > 600) {
                str = str.substring(0, 600) + "…";
            }
            synchronized (NOTES) {
                NOTES.add(new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + " " + str);
                while (NOTES.size() > 400) {
                    NOTES.remove(0);
                }
            }
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static String notesText(int i) {
        StringBuilder sb = new StringBuilder();
        synchronized (NOTES) {
            for (int max = Math.max(0, NOTES.size() - i); max < NOTES.size(); max++) {
                sb.append(NOTES.get(max)).append('\n');
            }
        }
        return sb.toString();
    }

    private boolean hasDuraSpeed() {
        Boolean bool = this.duraSpeed;
        if (bool == null) {
            try {
                this.app.getPackageManager().getPackageInfo(DURASPEED, 0);
                bool = Boolean.TRUE;
            } catch (Exception e) {
                bool = Boolean.FALSE;
            }
            this.duraSpeed = bool;
        }
        return bool.booleanValue();
    }

    private Engine(Context context) {
        this.bgTest = testState("idle", "");
        this.app = context;
        this.prefs = new Prefs(context);
        String log = this.prefs.log();
        if (log.length() > 0) {
            this.hub.restore(log);
        }
        String notes = this.prefs.notes();
        if (notes.length() > 0) {
            synchronized (NOTES) {
                String[] split = notes.split("\n");
                for (String str : split) {
                    if (str.length() > 0) {
                        NOTES.add(str);
                    }
                }
            }
        }
        this.agent = new Agent(new Proxy(), this, this.client);
        this.agent.setReplySink(new AutoSink());
        this.customers = new FileCustomerStore(context);
        this.replyBudget = loadBudget();
        this.replyLog = loadLog();
        note("---- engine started, version 2.2");
        if (this.prefs.running() > 0) {
            this.prefs.setRunning(0L);
            this.prefs.setStalled(System.currentTimeMillis());
            note("the app was closed in the middle of the previous task");
            this.hub.emit("error", "أُغلق «مساعد الهاتف» قبل أن يُكمل هذا الأمر. إن لم تغلقه أنت فقد أوقفه نظام الهاتف حين صار في الخلفية. اضغط «إعداد» أعلى المحادثة ونفّذ خطوات «العمل في الخلفية»، ثم أعد الأمر.");
            this.prefs.saveLog(this.hub.dump());
        }
        if (this.prefs.bgRun() > 0) {
            this.prefs.setBgRun(0L);
            this.prefs.setStalled(System.currentTimeMillis());
            this.prefs.setBgOk(false);
            note("the app was closed during the background test");
            this.bgTest = testState("fail", phone() + "✗ أُغلق «مساعد الهاتف» حين خرج إلى الخلفية، قبل أن ينتهي الاختبار\n");
        }
        this.prefs.addListener(new Prefs.Listener() { // from class: com.phoneagent.app.Engine.1
            @Override // com.phoneagent.app.Prefs.Listener
            public void onSettingsChanged() {
                Engine.this.keepAlive("settings");
                Engine.this.ensureAuto(AUTO_FIRST_MS);
            }
        });
        ensureAuto(AUTO_FIRST_MS);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static String phone() {
        return Build.MANUFACTURER + " " + Build.MODEL + "، أندرويد " + Build.VERSION.RELEASE + "\n\n";
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static JSONObject testState(String str, String str2) {
        try {
            return keyState(str, str2).put("at", System.currentTimeMillis());
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    public void keepAlive(String str) {
        boolean z = true;
        try {
            String text = this.prefs.text("keepAlive");
            if ("always".equals(text)) {
                if (!this.prefs.flag("onboarded") || AgentService.get() == null) {
                    z = false;
                }
            } else if (!"tasks".equals(text) || !(this.tasking || this.prefs.flag("autoReply"))) {
                // While auto-reply is on the scheduler lives in this process, so the service stays up between runs.
                z = false;
            }
            if (!z) {
                KeepAliveService.stop(this.app);
                return;
            }
            KeepAliveService.ensure(this.app, str);
        } catch (RuntimeException e) {
            note("keepAlive: " + e);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public synchronized void holdAwake(boolean z) {
        PowerManager powerManager;
        try {
            if (z) {
                if ((this.wake == null || !this.wake.isHeld()) && (powerManager = (PowerManager) this.app.getSystemService("power")) != null) {
                    String lowerCase = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.US);
                    this.wake = powerManager.newWakeLock(1, (lowerCase.contains("huawei") || lowerCase.contains("honor")) ? "LocationManagerService" : "phoneagent:task");
                    this.wake.setReferenceCounted(false);
                    this.wake.acquire(1800000L);
                }
            } else if (this.wake != null) {
                if (this.wake.isHeld()) {
                    this.wake.release();
                }
                this.wake = null;
            }
        } catch (RuntimeException e) {
            note("wake lock: " + e);
        }
    }

    private final class StallWatch extends Thread {
        private static final long LONG = 4000;
        volatile int count;
        private final boolean guard;
        volatile boolean on;
        volatile long worst;

        StallWatch(boolean z) {
            super("stall-watch");
            this.on = true;
            this.guard = z;
            setDaemon(true);
        }

        void end() {
            this.on = false;
            interrupt();
        }

        @Override // java.lang.Thread, java.lang.Runnable
        public void run() {
            long elapsedRealtime = SystemClock.elapsedRealtime();
            while (this.on) {
                try {
                    Thread.sleep(400L);
                    long elapsedRealtime2 = (SystemClock.elapsedRealtime() - elapsedRealtime) - 400;
                    if (elapsedRealtime2 > this.worst) {
                        this.worst = elapsedRealtime2;
                    }
                    if (elapsedRealtime2 > LONG) {
                        this.count++;
                        Engine.note("the system held the app up for " + elapsedRealtime2 + " ms (keep-alive service: " + KeepAliveService.running() + ", battery unrestricted: " + Engine.this.batteryFree() + ")");
                        if (this.guard) {
                            for (int i = 0; i < 6 && !Engine.this.chatVisible; i++) {
                                Thread.sleep(150L);
                            }
                            if (this.on && Engine.this.chatVisible && Engine.this.busy()) {
                                Engine.this.frozen = elapsedRealtime2;
                                Engine.note("the task is given up: it only ran again because this app was reopened");
                                Engine.this.stop();
                                return;
                            }
                        }
                    }
                } catch (InterruptedException e) {
                    return;
                }
                elapsedRealtime = SystemClock.elapsedRealtime();
            }
        }
    }

    private String frozenText() {
        return "أوقف نظام الهاتف «مساعد الهاتف» " + Math.max(1L, this.frozen / 1000) + " ثانية حين صار في الخلفية، فلم يستطع إكمال المهمة. " + SETUP;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static AgentService service() {
        AgentService agentService = AgentService.get();
        if (agentService == null) {
            Engine engine = instance;
            throw new Agent.Problem(noServiceText(engine != null ? engine.app : null));
        }
        return agentService;
    }

    /** True when the accessibility service is switched on in Settings (it may still be unbound). */
    static boolean serviceEnabled(Context context) {
        if (context == null) {
            return false;
        }
        try {
            String list = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (list == null) {
                return false;
            }
            ComponentName own = new ComponentName(context, (Class<?>) AgentService.class);
            for (String part : list.split(":")) {
                ComponentName name = ComponentName.unflattenFromString(part.trim());
                if (own.equals(name)) {
                    return true;
                }
            }
            return false;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static String noServiceText(Context context) {
        return (context == null || !serviceEnabled(context)) ? "خدمة إمكانية الوصول متوقفة. فعّلها من إعدادات الهاتف." : "خدمة إمكانية الوصول مفعّلة لكنها لا تعمل. افتح إعدادات إمكانية الوصول، أطفئ «مساعد الهاتف» ثم شغّله من جديد.";
    }

    private boolean keyguardLocked() {
        try {
            KeyguardManager keyguardManager = (KeyguardManager) this.app.getSystemService(Context.KEYGUARD_SERVICE);
            return keyguardManager != null && keyguardManager.isKeyguardLocked();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static final class Proxy implements Device {
        private Proxy() {
        }

        @Override // com.phoneagent.app.core.Device
        public Screen readScreen(boolean z) {
            return Engine.service().readScreen(z);
        }

        @Override // com.phoneagent.app.core.Device
        public String foreground() {
            return Engine.service().foreground();
        }

        @Override // com.phoneagent.app.core.Device
        public byte[] screenshot(int i, int i2, int i3) {
            return Engine.service().screenshot(i, i2, i3);
        }

        @Override // com.phoneagent.app.core.Device
        public String screenshotProblem() {
            return Engine.service().screenshotProblem();
        }

        @Override // com.phoneagent.app.core.Device
        public boolean tap(int i, int i2, long j) {
            return Engine.service().tap(i, i2, j);
        }

        @Override // com.phoneagent.app.core.Device
        public boolean swipe(int i, int i2, int i3, int i4, long j) {
            return Engine.service().swipe(i, i2, i3, i4, j);
        }

        @Override // com.phoneagent.app.core.Device
        public boolean click(UiNode uiNode) {
            return Engine.service().click(uiNode);
        }

        @Override // com.phoneagent.app.core.Device
        public boolean scrollNode(UiNode uiNode, boolean z) {
            return Engine.service().scrollNode(uiNode, z);
        }

        @Override // com.phoneagent.app.core.Device
        public boolean clickAt(int i, int i2) {
            return Engine.service().clickAt(i, i2);
        }

        @Override // com.phoneagent.app.core.Device
        public boolean ownFront() {
            return Engine.service().ownFront();
        }

        @Override // com.phoneagent.app.core.Device
        public int touchWorks() {
            return Engine.service().touchWorks();
        }

        @Override // com.phoneagent.app.core.Device
        public String setText(UiNode uiNode, String str, boolean z) {
            return Engine.service().setText(uiNode, str, z);
        }

        @Override // com.phoneagent.app.core.Device
        public boolean imeEnter() {
            return Engine.service().imeEnter();
        }

        @Override // com.phoneagent.app.core.Device
        public String key(String str) {
            return Engine.service().key(str);
        }

        @Override // com.phoneagent.app.core.Device
        public String[] resolveApp(String str) {
            return Engine.service().resolveApp(str);
        }

        @Override // com.phoneagent.app.core.Device
        public String launch(String str) {
            return Engine.service().launch(str);
        }

        @Override // com.phoneagent.app.core.Device
        public List<String[]> listApps() {
            return Engine.service().listApps();
        }

        @Override // com.phoneagent.app.core.Device
        public String openUrl(String str) {
            return Engine.service().openUrl(str);
        }

        @Override // com.phoneagent.app.core.Device
        public String deviceInfo() {
            return Engine.service().deviceInfo();
        }

        @Override // com.phoneagent.app.core.Device
        public String setVolume(String str, int i) {
            return Engine.service().setVolume(str, i);
        }

        @Override // com.phoneagent.app.core.Device
        public String flashlight(boolean z) {
            return Engine.service().flashlight(z);
        }

        @Override // com.phoneagent.app.core.Device
        public void settle(long j, boolean z) throws InterruptedException {
            Engine.service().settle(j, z);
        }

        @Override // com.phoneagent.app.core.Device
        public int imeEnterResult() {
            return ((Device) Engine.service()).imeEnterResult();
        }

        @Override // com.phoneagent.app.core.Device
        public boolean longClick(UiNode uiNode) {
            return ((Device) Engine.service()).longClick(uiNode);
        }

        @Override // com.phoneagent.app.core.Device
        public String setAlarm(int hour, int minute, String label) {
            return ((Device) Engine.service()).setAlarm(hour, minute, label);
        }

        @Override // com.phoneagent.app.core.Device
        public String setTimer(int seconds, String label) {
            return ((Device) Engine.service()).setTimer(seconds, label);
        }

        @Override // com.phoneagent.app.core.Device
        public String openSettings(String page) {
            return ((Device) Engine.service()).openSettings(page);
        }
    }

    @Override // com.phoneagent.app.core.Host
    public void emit(String str, String str2) {
        if (isAutoHere()) {
            autoEmit(str, str2);
            return;
        }
        if (this.frozen > 0 && "info".equals(str) && str2 != null && str2.startsWith("تم الإيقاف")) {
            str = "error";
            str2 = frozenText();
        }
        this.hub.emit(str, str2);
        if ("step".equals(str)) {
            pill(str2);
            checkpoint();
        }
    }

    private void checkpoint() {
        long elapsedRealtime = SystemClock.elapsedRealtime();
        if (elapsedRealtime - this.savedAt >= 2500) {
            this.savedAt = elapsedRealtime;
            try {
                this.prefs.saveLog(this.hub.dump());
                this.prefs.saveNotes(notesText(400));
            } catch (RuntimeException e) {
                note("checkpoint: " + e);
            }
        }
    }

    @Override // com.phoneagent.app.core.Host
    public String ask(final String str, final String str2) throws InterruptedException {
        if (isAutoHere()) {
            // Nobody can answer during an automatic reply: end the run instead of waiting for the owner.
            stopAuto("سأل المساعد سؤالاً أثناء الرد التلقائي فتوقّف، ولا أحد يجيب الآن.");
            throw new InterruptedException("automatic reply cannot ask");
        }
        String ask = this.hub.ask(str, str2, new Runnable() { // from class: com.phoneagent.app.Engine.2
            @Override // java.lang.Runnable
            public void run() {
                Engine.this.pill("ينتظر ردّك");
                Engine.this.openPrompt(str2, str);
            }
        });
        if (ask != null) {
            pill("يتابع العمل…");
            Thread.sleep(450L);
        }
        return ask;
    }

    @Override // com.phoneagent.app.core.Host
    public boolean stopped() {
        return this.hub.stopped() || (this.autoStop && isAutoHere());
    }

    @Override // com.phoneagent.app.core.Host
    public void progress(int i, String str) {
        if (isAutoHere()) {
            if (str != null) {
                pill(str);
            }
            return;
        }
        this.hub.progress(i);
        if (str != null) {
            this.hub.setActivity(str);
            pill(str);
        }
    }

    @Override // com.phoneagent.app.core.Host
    public void trace(String str) {
        note(str);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void pill(String str) {
        AgentService agentService = AgentService.get();
        if (agentService != null) {
            agentService.overlay().status(this.hub.step(), str);
        }
    }

    public String start(final String str, final String str2) {
        if (autoRunAlive()) {
            // A task the user starts wins over an automatic reply run: stop that run and wait until it has ended.
            stopAuto("بدأتَ مهمة يدوية فتوقّف الرد التلقائي. يعود تلقائياً بعد انتهائها.");
            if (Looper.myLooper() == Looper.getMainLooper()) {
                // Overlay and PromptActivity call this on the UI thread: never wait here, ask the owner to send again.
                return "أوقفتُ الرد التلقائي للتو. أرسل المهمة مرة أخرى بعد لحظة.";
            }
            Thread auto = autoThread;
            if (auto != null) {
                try {
                    auto.join(8000L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return "المساعد مشغول بمهمة أخرى.";
                }
            }
        }
        return startTask(str, str2);
    }

    private synchronized String startTask(final String str, final String str2) {
        if (str == null || str.trim().length() == 0) {
            return "اكتب ما تريد تنفيذه.";
        }
        if (str.length() > 6000) {
            return "النص طويل جداً.";
        }
        if (this.worker != null && this.worker.isAlive()) {
            return "المساعد مشغول بمهمة أخرى.";
        }
        if ("running".equals(this.bgTest.optString("state"))) {
            return "انتظر انتهاء اختبار العمل في الخلفية.";
        }
        if ("bubble".equals(str2) && keyguardLocked()) {
            return "افتح قفل الهاتف أولاً.";
        }
        if (AgentService.get() == null) {
            return noServiceText(this.app);
        }
        final Config config = this.prefs.config();
        if (config.apiKey.length() == 0) {
            return "أضف مفتاح Claude API أولاً.";
        }
        this.hub.clearStop();
        this.hub.newTask();
        this.hub.emit("user", str.trim());
        this.hub.progress(0);
        this.hub.setStatus("working");
        this.worker = new Thread(new Runnable() { // from class: com.phoneagent.app.Engine.3
            @Override // java.lang.Runnable
            public void run() {
                Engine.this.runTask(str.trim(), str2, config);
            }
        }, "phone-agent");
        this.worker.start();
        return "";
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void runTask(String str, String str2, Config config) {
        Agent.Outcome outcome = null;
        StallWatch stallWatch = new StallWatch(true);
        this.frozen = 0L;
        this.tasking = true;
        try {
            this.prefs.saveLog(this.hub.dump());
            this.prefs.setRunning(System.currentTimeMillis());
            AgentService agentService = AgentService.get();
            if (agentService != null) {
                agentService.overlay().taskStarted();
            }
            note("task started from " + str2 + (agentService == null ? ", service missing" : "") + ", keep-alive service: " + KeepAliveService.running() + ", battery unrestricted: " + batteryFree());
            keepAlive("task");
            KeepAliveService.setWorking(this.app, true);
            holdAwake(true);
            stallWatch.start();
            if ("bubble".equals(str2)) {
                Thread.sleep(550L);
            }
            if (agentService != null && agentService.touchWorks() < 0) {
                try {
                    if ("lost".equals(agentService.handsTest()[0]) && !this.toldTouch) {
                        this.toldTouch = true;
                        this.hub.emit("info", "هذا الهاتف لا يوصل اللمسات التي يرسلها المساعد، فسيضغط على العناصر مباشرة بدل اللمس.");
                    }
                } catch (RuntimeException e) {
                    note("hands test before the task: " + e);
                }
            }
            outcome = this.agent.run(str, str2, config);
            note("task ended: " + outcome.status + " after " + outcome.steps + " steps");
        } catch (InterruptedException e2) {
            emit("info", "تم الإيقاف.");
            outcome = new Agent.Outcome();
            outcome.status = "stopped";
        } catch (Throwable th) {
            note("task crashed: " + th);
            this.hub.emit("error", "خطأ غير متوقع: " + th);
        } finally {
            stallWatch.end();
            if (this.frozen > 0 || stallWatch.count > 0) {
                this.prefs.setStalled(System.currentTimeMillis());
            }
            if (this.frozen == 0 && stallWatch.count > 0) {
                this.hub.emit("info", "أوقف نظام الهاتف «مساعد الهاتف» " + Math.max(1L, stallWatch.worst / 1000) + " ثانية أثناء هذه المهمة. إن توقّف في منتصف المهام فاضغط «إعداد» أعلى المحادثة ونفّذ خطوات «العمل في الخلفية».");
            }
            this.hub.setStatus("idle");
            Thread.interrupted();
            holdAwake(false);
            KeepAliveService.setWorking(this.app, false);
            try {
                this.prefs.saveLog(this.hub.dump());
            } catch (RuntimeException e3) {
                note("saveLog: " + e3);
            }
            try {
                finishTask(outcome, str2);
            } catch (RuntimeException e4) {
                note("finishTask: " + e4);
            }
            try {
                this.prefs.saveNotes(notesText(400));
            } catch (RuntimeException e5) {
                note("saveNotes: " + e5);
            }
            try {
                this.prefs.setRunning(0L);
            } catch (RuntimeException e6) {
                note("setRunning: " + e6);
            }
            this.tasking = false;
            keepAlive("task ended");
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public boolean batteryFree() {
        try {
            PowerManager powerManager = (PowerManager) this.app.getSystemService("power");
            if (powerManager != null) {
                if (powerManager.isIgnoringBatteryOptimizations(this.app.getPackageName())) {
                    return true;
                }
            }
            return false;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void finishTask(Agent.Outcome outcome, String str) {
        boolean z;
        final String str2;
        AgentService agentService = AgentService.get();
        String text = this.prefs.text("afterFinish");
        String str3 = outcome == null ? "error" : outcome.status;
        String str4 = outcome == null ? "" : outcome.message;
        boolean equals = "stopped".equals(str3);
        boolean z2 = equals && this.frozen > 0;
        if (equals) {
            z = false;
        } else if ("done".equals(str3)) {
            z = "chat".equals(text) || ("auto".equals(text) && !outcome.stay);
        } else {
            z = !"stay".equals(text);
        }
        if (z2) {
            str2 = frozenText();
        } else {
            str2 = equals ? "تم الإيقاف." : str4;
        }
        final boolean z3 = "error".equals(str3) || z2;
        if (agentService != null) {
            if (this.chatVisible) {
                agentService.overlay().taskEnded(null, false);
            } else if (z) {
                final int i = this.chatSeq;
                boolean openChat = openChat();
                final boolean z4 = !openChat || this.uiBlocked;
                agentService.overlay().taskEnded(z4 ? str2 : null, z3);
                if (openChat) {
                    this.main.postDelayed(new Runnable() { // from class: com.phoneagent.app.Engine.4
                        @Override // java.lang.Runnable
                        public void run() {
                            if (Engine.this.chatVisible || Engine.this.chatSeq != i) {
                                Engine.this.uiBlocked = false;
                                return;
                            }
                            if (!z4 && !Engine.this.busy()) {
                                if (Engine.this.keyguardLocked()) {
                                    Engine.note("the chat did not come to the front: the phone is locked");
                                } else {
                                    Engine.this.uiBlocked = true;
                                    Engine.note("the chat did not come to the front: this phone blocks screens opened from the background");
                                }
                                AgentService agentService2 = AgentService.get();
                                if (agentService2 != null) {
                                    agentService2.overlay().card(str2, z3);
                                }
                            }
                        }
                    }, 1800L);
                }
            } else {
                agentService.overlay().taskEnded(str2, z3);
            }
        }
        if (!equals && this.prefs.flag("vibrate")) {
            vibrate();
        }
        if (equals || !this.prefs.flag("notify") || this.chatVisible || str4.length() <= 0) {
            return;
        }
        notifyResult(str4);
    }

    public void stop() {
        Thread thread;
        this.hub.requestStop();
        synchronized (this) {
            thread = this.worker;
        }
        if (thread != null) {
            thread.interrupt();
        }
        new Thread(new Runnable() { // from class: com.phoneagent.app.Engine.5
            @Override // java.lang.Runnable
            public void run() {
                Engine.this.client.cancel();
            }
        }, "cancel").start();
    }

    public boolean busy() {
        boolean z;
        synchronized (this) {
            z = this.worker != null && this.worker.isAlive();
        }
        return z;
    }

    public boolean answer(String str, String str2) {
        return this.hub.answer(str, str2);
    }

    public synchronized boolean newChat() {
        boolean z;
        if (this.worker == null || !this.worker.isAlive()) {
            this.agent.reset();
            this.hub.clear();
            this.prefs.saveLog(this.hub.dump());
            z = true;
        } else {
            z = false;
        }
        return z;
    }

    public void setChatVisible(boolean z) {
        this.chatVisible = z;
        if (z) {
            this.chatSeq++;
        }
        AgentService agentService = AgentService.get();
        if (agentService != null) {
            agentService.overlay().refresh();
        }
    }

    public boolean chatVisible() {
        return this.chatVisible;
    }

    public void promptShown() {
        this.promptSeen = this.promptSeq.get();
        this.uiBlocked = false;
        AgentService agentService = AgentService.get();
        if (agentService != null) {
            agentService.overlay().dropSheet();
        }
    }

    public boolean backgroundBlocked() {
        return this.uiBlocked || this.agent.launchBlocked();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static JSONObject keyState(String str, String str2) {
        try {
            return new JSONObject().put("state", str).put("message", str2);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    public void saveKey(String str) {
        final String trim = str == null ? "" : str.trim();
        if (trim.length() != 0) {
            this.keyTest = keyState("testing", "");
            new Thread(new Runnable() { // from class: com.phoneagent.app.Engine.6
                @Override // java.lang.Runnable
                public void run() {
                    try {
                        JSONObject all = Engine.this.prefs.all();
                        all.put("apiKey", trim);
                        String test = new ClaudeClient().test(new Config(all));
                        if (test == null) {
                            Engine.this.prefs.setKey(trim);
                            Engine.this.keyTest = Engine.keyState("ok", "");
                        } else {
                            Engine.this.keyTest = Engine.keyState("error", test);
                        }
                    } catch (Throwable th) {
                        Engine.this.keyTest = Engine.keyState("error", "تعذّر التحقق: " + th.getMessage());
                    }
                }
            }, "key-test").start();
        } else {
            this.keyTest = keyState("error", "الصق المفتاح أولاً.");
        }
    }

    public void runSelfTest() {
        if (busy()) {
            this.selfTest = keyState("done", "المساعد ينفّذ مهمة الآن. أعد الفحص بعد انتهائها.");
            return;
        }
        if (!"running".equals(this.selfTest.optString("state"))) {
            this.selfTest = keyState("running", "");
            new Thread(new Runnable() { // from class: com.phoneagent.app.Engine.7
                @Override // java.lang.Runnable
                public void run() {
                    StringBuilder sb = new StringBuilder();
                    try {
                        sb.append("Phone Agent ").append(Engine.VERSION).append(" — ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(", Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n\n");
                        AgentService agentService = AgentService.get();
                        sb.append(agentService != null ? "✓ خدمة إمكانية الوصول تعمل\n" : "✗ خدمة إمكانية الوصول متوقفة\n");
                        if (agentService != null) {
                            try {
                                sb.append("✓ قراءة الشاشة: ").append(agentService.probe()).append('\n');
                            } catch (Throwable th) {
                                sb.append("✗ قراءة الشاشة فشلت: ").append(th).append('\n');
                            }
                            try {
                                sb.append(Engine.handsLine(agentService.handsTest()));
                            } catch (Throwable th2) {
                                sb.append("✗ فحص اللمس فشل: ").append(th2).append('\n');
                            }
                            try {
                                byte[] screenshot = agentService.screenshot(270, 600, 50);
                                if (screenshot != null) {
                                    sb.append("✓ لقطة الشاشة تعمل (").append(screenshot.length / 1024).append(" KB)\n");
                                } else {
                                    sb.append("✗ لقطة الشاشة غير متاحة: ").append(agentService.screenshotProblem()).append('\n');
                                }
                            } catch (Throwable th3) {
                                sb.append("✗ لقطة الشاشة فشلت: ").append(th3).append('\n');
                            }
                            try {
                                sb.append("✓ التطبيقات المرئية للمساعد: ").append(agentService.listApps().size()).append('\n');
                            } catch (Throwable th4) {
                                sb.append("✗ قائمة التطبيقات فشلت: ").append(th4).append('\n');
                            }
                        }
                        Config config = Engine.this.prefs.config();
                        if (config.apiKey.length() == 0) {
                            sb.append("✗ مفتاح API غير مضاف\n");
                        } else {
                            ClaudeClient claudeClient = new ClaudeClient();
                            String test = claudeClient.test(config);
                            sb.append(test == null ? "✓ الاتصال بـ Claude يعمل بالنموذج " + config.model + "\n" : "✗ الاتصال بـ Claude: " + test + "\n");
                            if (test == null) {
                                try {
                                    sb.append("✓ طلب كامل بالأدوات: ").append(claudeClient.probe(config)).append('\n');
                                } catch (ClaudeClient.ApiException e) {
                                    sb.append("✗ طلب كامل بالأدوات: ").append(e.getMessage()).append(" [").append(e.status).append(' ').append(e.type).append("] ").append(e.detail).append('\n');
                                }
                            }
                        }
                        sb.append(Engine.this.backgroundBlocked() ? "✗ الهاتف يمنع فتح التطبيقات أو النوافذ من الخلفية (يعمل المساعد بالطريقة البديلة)\n" : "✓ لم يُرصد منع لفتح التطبيقات من الخلفية\n");
                        sb.append(Engine.this.batteryFree() ? "✓ مسموح له بالعمل دون قيود البطارية\n" : "✗ البطارية مقيّدة: قد يوقفه النظام في الخلفية\n");
                        sb.append(KeepAliveService.running() ? "✓ خدمة البقاء في الخلفية تعمل\n" : "✗ خدمة البقاء في الخلفية لا تعمل\n");
                        if (Engine.this.prefs.stalled() > 0) {
                            sb.append("✗ سبق أن أوقف النظام المساعد أثناء مهمة. شغّل «اختبار العمل في الخلفية»\n");
                        }
                    } catch (Throwable th5) {
                        sb.append("✗ توقف الفحص: ").append(th5).append('\n');
                    }
                    Engine.this.selfTest = Engine.keyState("done", sb.toString());
                    for (String str : sb.toString().split("\n")) {
                        if (str.trim().length() > 0) {
                            Engine.note("self-test: " + str.trim());
                        }
                    }
                }
            }, "self-test").start();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static String handsLine(String[] strArr) {
        StringBuilder sb = new StringBuilder();
        if ("ok".equals(strArr[0])) {
            sb.append("✓ اللمس يصل فعلاً إلى الشاشة\n");
        } else if ("lost".equals(strArr[0])) {
            sb.append("✗ النظام قبل اللمسة لكنها لم تصل إلى الشاشة\n");
        } else if ("refused".equals(strArr[0])) {
            sb.append("✗ النظام رفض إرسال اللمسة\n");
        } else {
            sb.append("✗ تعذّر فحص اللمس\n");
        }
        if ("ok".equals(strArr[1])) {
            sb.append("✓ النقر المباشر على العناصر يعمل\n");
        } else if (!"unknown".equals(strArr[1])) {
            sb.append("✗ النقر المباشر على العناصر لا يعمل\n");
        }
        return sb.toString();
    }

    public void runBackgroundTest() {
        synchronized (this) {
            if ("running".equals(this.bgTest.optString("state")) || busy()) {
                return;
            }
            this.bgTest = testState("running", "");
        }
        {
            new Thread(new Runnable() { // from class: com.phoneagent.app.Engine.8
                @Override // java.lang.Runnable
                public void run() {
                    StringBuilder sb = new StringBuilder();
                    boolean z = false;
                    StallWatch stallWatch = Engine.this.new StallWatch(false);
                    try {
                        AgentService agentService = AgentService.get();
                        if (agentService == null) {
                            sb.append("✗ خدمة إمكانية الوصول متوقفة\n");
                        } else {
                            Engine.this.prefs.setBgRun(System.currentTimeMillis());
                            Engine.this.tasking = true;
                            Engine.this.keepAlive("background test");
                            Engine.this.holdAwake(true);
                            long elapsedRealtime = SystemClock.elapsedRealtime();
                            String key = agentService.key("home");
                            stallWatch.start();
                            Thread.sleep(1600L);
                            Screen readScreen = agentService.readScreen(false);
                            String reach = new ClaudeClient().reach(Engine.this.prefs.config());
                            Thread.sleep(600L);
                            String[] handsTest = agentService.handsTest();
                            long elapsedRealtime2 = 6500 - (SystemClock.elapsedRealtime() - elapsedRealtime);
                            if (elapsedRealtime2 > 0) {
                                Thread.sleep(elapsedRealtime2);
                            }
                            stallWatch.end();
                            long j = stallWatch.worst;
                            boolean z2 = j < 1500;
                            boolean z3 = !readScreen.own && readScreen.nodes.size() > 0;
                            boolean z4 = ("ok".equals(handsTest[0]) || "ok".equals(handsTest[1]) || "unknown".equals(handsTest[0])) ? false : true;
                            sb.append(z2 ? "✓ بقي المساعد يعمل وهو في الخلفية\n" : "✗ أوقف النظام المساعد " + Math.max(1L, j / 1000) + " ثانية وهو في الخلفية\n");
                            sb.append(reach == null ? "✓ الإنترنت متاح له في الخلفية\n" : "✗ الإنترنت مقطوع عنه في الخلفية\n");
                            if (readScreen.own) {
                                sb.append("✗ لم يخرج التطبيق من الواجهة").append(key == null ? "" : " (رفض النظام زر الشاشة الرئيسية)").append("\n");
                            } else if (z3) {
                                sb.append("✓ قرأ شاشة تطبيق آخر: ").append(readScreen.nodes.size()).append(" عنصراً\n");
                            } else {
                                sb.append("✗ لم يجد عناصر يقرؤها في الشاشة الرئيسية\n");
                            }
                            sb.append(Engine.handsLine(handsTest));
                            sb.append(Engine.this.batteryFree() ? "✓ البطارية غير مقيّدة له\n" : "✗ البطارية مقيّدة له\n");
                            sb.append(KeepAliveService.running() ? "✓ إشعار البقاء نشطاً يعمل\n" : "✗ إشعار البقاء نشطاً لا يعمل\n");
                            z = z2 && reach == null && z3 && !z4;
                            Engine.note("background test: front " + (readScreen.pkg.length() > 0 ? readScreen.pkg : "?") + ", worst hold-up " + j + " ms, network " + (reach == null ? "ok" : reach));
                            Engine.this.prefs.setBgOk(z);
                            if (z) {
                                Engine.this.prefs.setStalled(0L);
                            } else if (!z2) {
                                Engine.this.prefs.setStalled(System.currentTimeMillis());
                            }
                        }
                    } catch (Throwable th) {
                        sb.append("✗ توقف الاختبار: ").append(th).append('\n');
                    } finally {
                        stallWatch.end();
                        try {
                            Engine.this.prefs.setBgRun(0L);
                        } catch (RuntimeException e) {
                            Engine.note("setBgRun: " + e);
                        }
                        synchronized (Engine.this) {
                            if (!Engine.this.busy()) {
                                Engine.this.holdAwake(false);
                                Engine.this.tasking = false;
                            }
                        }
                        Engine.this.keepAlive("background test ended");
                    }
                    Engine.this.bgTest = Engine.testState(z ? "pass" : "fail", Engine.phone() + ((Object) sb));
                    for (String str : sb.toString().split("\n")) {
                        if (str.trim().length() > 0) {
                            Engine.note("background test: " + str.trim());
                        }
                    }
                    try {
                        Engine.this.prefs.saveNotes(Engine.notesText(400));
                    } catch (RuntimeException e4) {
                        Engine.note("saveNotes: " + e4);
                    }
                    if (Engine.this.prefs.flag("vibrate")) {
                        Engine.this.vibrate();
                    }
                    final boolean ok = z;
                    final int seen = Engine.this.chatSeq;
                    if (Engine.this.chatVisible) {
                        return;
                    }
                    if (!Engine.this.openChat() || Engine.this.uiBlocked) {
                        Engine.this.showTestCard(ok);
                    } else {
                        Engine.this.main.postDelayed(new Runnable() { // from class: com.phoneagent.app.Engine.8.1
                            @Override // java.lang.Runnable
                            public void run() {
                                if (!Engine.this.chatVisible && Engine.this.chatSeq == seen) {
                                    Engine.this.showTestCard(ok);
                                }
                            }
                        }, 1800L);
                    }
                }
            }, "background-test").start();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showTestCard(boolean z) {
        AgentService agentService = AgentService.get();
        if (agentService != null) {
            agentService.overlay().card("انتهى اختبار العمل في الخلفية. افتح «مساعد الهاتف» لترى النتيجة.", !z);
        }
    }

    private static String hint(String str) {
        return str.length() < 8 ? "••••" : "sk-ant-••••" + str.substring(str.length() - 4);
    }

    public static boolean notificationsAllowed(Context context) {
        if (Build.VERSION.SDK_INT >= 33) {
            return context.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == 0;
        }
        NotificationManager notificationManager = (NotificationManager) context.getSystemService("notification");
        return notificationManager == null || notificationManager.areNotificationsEnabled();
    }

    public JSONObject settingsForUi() {
        JSONObject all = this.prefs.all();
        all.remove("apiKey");
        return all;
    }

    public JSONObject state(int i, Context context) {
        JSONObject jSONObject = new JSONObject();
        try {
            String str = this.prefs.config().apiKey;
            Object question = this.hub.question();
            JSONObject put = jSONObject.put("boot", this.hub.boot()).put("status", this.hub.status()).put("step", this.hub.step()).put("activity", this.hub.activity());
            if (question == null) {
                question = JSONObject.NULL;
            }
            put.put("question", question).put("events", this.hub.since(i)).put("last", this.hub.last()).put("service", AgentService.get() != null).put("serviceEnabled", serviceEnabled(this.app)).put("hasKey", str.length() > 0).put("keyHint", hint(str)).put("keyTest", this.keyTest).put("selfTest", this.selfTest).put("bgTest", this.bgTest).put("settings", settingsForUi()).put("version", VERSION).put("crash", this.prefs.crash());
            PowerManager powerManager = (PowerManager) this.app.getSystemService("power");
            jSONObject.put("device", new JSONObject().put("model", (Build.MANUFACTURER + " " + Build.MODEL).trim()).put("android", Build.VERSION.RELEASE).put("sdk", Build.VERSION.SDK_INT).put("canScreenshot", Build.VERSION.SDK_INT >= 30).put("notifications", notificationsAllowed(this.app)).put("bgBlocked", backgroundBlocked()).put("maker", (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.US)).put("stalled", this.prefs.stalled() > 0).put("bgOk", this.prefs.bgOk()).put("duraspeed", hasDuraSpeed()).put("alive", KeepAliveService.running()).put("battery", powerManager != null && powerManager.isIgnoringBatteryOptimizations(this.app.getPackageName())));
            jSONObject.put("systemDark", (context.getResources().getConfiguration().uiMode & 48) == 32);
        } catch (JSONException e) {
            note("state: " + e);
        }
        return jSONObject;
    }

    public String diagnostics() {
        StringBuilder sb = new StringBuilder();
        sb.append("Phone Agent ").append(VERSION).append('\n');
        sb.append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" (").append(Build.BRAND).append(", ").append(Build.DISPLAY).append("), Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        AgentService svc = AgentService.get();
        sb.append("service: ").append(svc != null).append(", service enabled in settings: ").append(serviceEnabled(this.app)).append(", status: ").append(this.hub.status()).append(", request shape: ").append(this.client.mode()).append(", screens blocked: ").append(this.uiBlocked).append(", launches blocked: ").append(this.agent.launchBlocked()).append(", keep-alive service: ").append(KeepAliveService.running()).append(", battery unrestricted: ").append(batteryFree()).append(", paused before: ").append(this.prefs.stalled() > 0).append(", DuraSpeed: ").append(hasDuraSpeed()).append(", touch arrives: ").append(svc == null ? "?" : String.valueOf(svc.touchWorks())).append('\n');
        JSONObject settings = settingsForUi();
        settings.remove("instructions");
        settings.remove("customModel");
        sb.append("settings: ").append(settings).append('\n');
        String crash = this.prefs.crash();
        if (crash.length() > 0) {
            sb.append("\n--- last crash ---\n").append(crash).append('\n');
        }
        sb.append("\n--- notes ---\n").append(notesText(170));
        sb.append("\n--- last events ---\n");
        JSONArray since = this.hub.since(Math.max(0, this.hub.last() - 40));
        for (int i = 0; i < since.length(); i++) {
            JSONObject optJSONObject = since.optJSONObject(i);
            if (optJSONObject != null) {
                String kind = optJSONObject.optString("kind");
                String text = optJSONObject.optString("text");
                if ("user".equals(kind) || "ask".equals(kind) || "answer".equals(kind) || "done".equals(kind) || "note".equals(kind)) {
                    text = "<" + text.length() + " chars>";
                } else {
                    text = text.replaceAll("«[^»]*»", "«…»");
                }
                sb.append(kind).append(": ").append(text).append('\n');
            }
        }
        return sb.toString();
    }

    private boolean startFromBest(Intent intent) {
        intent.addFlags(268435456);
        Context context = AgentService.get();
        if (context == null) {
            context = this.app;
        }
        try {
            context.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            note("startActivity failed: " + e);
            return false;
        }
    }

    public boolean openChat() {
        return startFromBest(new Intent(this.app, (Class<?>) MainActivity.class).addFlags(537001984));
    }

    /* JADX INFO: Access modifiers changed from: private */
    public boolean wanted(String str) {
        return "command".equals(str) ? !busy() : "asking".equals(this.hub.status());
    }

    /** Called after the user unlocks: a question whose prompt could not appear on the lock screen is shown now. */
    void unlocked() {
        final int seq = this.lockedPrompt;
        if (seq == 0) {
            return;
        }
        this.main.postDelayed(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                if (Engine.this.lockedPrompt != seq || seq != Engine.this.promptSeq.get() || Engine.this.promptSeen == seq) {
                    return;
                }
                JSONObject question = Engine.this.hub.question();
                if (question == null || Engine.this.chatVisible || !"asking".equals(Engine.this.hub.status()) || Engine.this.keyguardLocked()) {
                    return;
                }
                Engine.this.lockedPrompt = 0;
                AgentService agentService = AgentService.get();
                if (agentService != null) {
                    agentService.overlay().sheet(question.optString("kind"), question.optString("text"));
                }
            }
        }, 1700L);
    }

    public void openPrompt(final String str, String str2) {
        if ("command".equals(str) && keyguardLocked()) {
            return;
        }
        final String str3 = str2 == null ? "" : str2;
        final int incrementAndGet = this.promptSeq.incrementAndGet();
        boolean startFromBest = startFromBest(new Intent(this.app, (Class<?>) PromptActivity.class).putExtra("mode", str).putExtra("text", str3).addFlags(67174400));
        AgentService agentService = AgentService.get();
        if (agentService != null) {
            final boolean z = !startFromBest || this.uiBlocked;
            if (z) {
                agentService.overlay().sheet(str, str3);
            }
            if (startFromBest) {
                this.main.postDelayed(new Runnable() { // from class: com.phoneagent.app.Engine.9
                    @Override // java.lang.Runnable
                    public void run() {
                        if (Engine.this.promptSeen != incrementAndGet && !z && incrementAndGet == Engine.this.promptSeq.get() && Engine.this.wanted(str)) {
                            if (Engine.this.keyguardLocked()) {
                                // Not a background-launch block: the phone is locked. A pending question is shown after unlock.
                                if (!"command".equals(str)) {
                                    Engine.this.lockedPrompt = incrementAndGet;
                                }
                                Engine.note("the prompt screen did not appear: the phone is locked");
                                return;
                            }
                            Engine.this.uiBlocked = true;
                            Engine.note("the prompt screen did not appear: this phone blocks screens opened from the background");
                            AgentService agentService2 = AgentService.get();
                            if (agentService2 != null) {
                                agentService2.overlay().sheet(str, str3);
                            }
                        }
                    }
                }, 1700L);
            }
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void vibrate() {
        try {
            Vibrator vibrator = (Vibrator) this.app.getSystemService("vibrator");
            if (vibrator == null || !vibrator.hasVibrator()) {
                return;
            }
            vibrator.vibrate(VibrationEffect.createOneShot(60L, -1));
        } catch (RuntimeException e) {
            note("vibrate: " + e);
        }
    }

    private void notifyResult(String str) {
        postNotification(1, str);
    }

    private void postNotification(int id, String str) {
        NotificationManager notificationManager;
        try {
            if (notificationsAllowed(this.app) && (notificationManager = (NotificationManager) this.app.getSystemService("notification")) != null) {
                notificationManager.createNotificationChannel(new NotificationChannel("tasks", this.app.getString(R.string.channel_tasks), 3));
                notificationManager.notify(id, new Notification.Builder(this.app, "tasks").setSmallIcon(R.drawable.ic_mark).setContentTitle(this.app.getString(R.string.app_name)).setContentText(str).setStyle(new Notification.BigTextStyle().bigText(str)).setContentIntent(PendingIntent.getActivity(this.app, 0, new Intent(this.app, (Class<?>) MainActivity.class).addFlags(805306368), 201326592)).setAutoCancel(true).build());
            }
        } catch (RuntimeException e) {
            note("notify: " + e);
        }
    }

    // ---- Away auto-reply: answers the customers who wrote to the owner on Messenger ----
    // Honest limit: the screen-driven replies need the phone unlocked and awake. While it is locked the run is
    // skipped (or ends with a message) and the scheduler tries again at the next tick.

    /** The auto-reply state for the settings screen, as JSON. Safe from any thread. */
    public String autoReplyState() {
        try {
            long now = System.currentTimeMillis();
            long until = prefs.pausedUntil();
            boolean paused = until > now;
            JSONArray entries = new JSONArray();
            int tokens;
            int today;
            int hour;
            long lastRun;
            String summary;
            synchronized (replyLock) {
                tokens = replyBudget.tokensToday(now);
                today = replyBudget.repliesToday(now);
                hour = replyBudget.repliesLastHour(now);
                lastRun = autoLastRunMs;
                summary = autoLastSummary;
                for (int i = 0; i < replyLog.length() && i < AUTO_STATE_LOG; i++) {
                    JSONObject entry = replyLog.optJSONObject(i);
                    if (entry != null) {
                        entries.put(entry);
                    }
                }
            }
            return new JSONObject()
                    .put("enabled", prefs.config().autoReply)
                    .put("paused", paused)
                    .put("pausedUntilMs", paused ? until : 0L)
                    .put("running", autoRunAlive())
                    .put("lastRunMs", lastRun)
                    .put("lastSummary", summary)
                    .put("tokensToday", tokens)
                    .put("repliesToday", today)
                    .put("repliesLastHour", hour)
                    .put("log", entries)
                    .toString();
        } catch (JSONException e) {
            note("autoReplyState: " + e);
            return "{}";
        }
    }

    /** Turns the automatic replies on or off. Turning them off ends a run that is going. Any thread. */
    public void setAutoReply(boolean on) {
        try {
            prefs.setFromJson("autoReply", on ? "true" : "false");
        } catch (RuntimeException e) {
            note("setAutoReply: " + e);
        }
        if (!on) {
            stopAuto("أُطفئ الرد التلقائي.");
        }
        ensureAuto(AUTO_FIRST_MS);
    }

    /** Pauses the automatic replies for the given minutes (ends a run that is going); minutes <= 0 resumes. */
    public void pauseAutoReply(int minutes) {
        long now = System.currentTimeMillis();
        long until = minutes > 0 ? now + Math.min(minutes, 7 * 24 * 60) * 60000L : 0L;
        try {
            prefs.setPausedUntil(until);
            if (until > 0) {
                stopAuto("الرد التلقائي متوقف مؤقتاً بطلب منك.");
            }
            String text = until > 0
                    ? "أُوقف الرد التلقائي مؤقتاً حتى " + new SimpleDateFormat("HH:mm", Locale.US).format(new Date(until))
                    : "استُؤنف الرد التلقائي";
            synchronized (replyLock) {
                addLogLocked("run", "", text, now);
                saveReplyLocked();
            }
        } catch (RuntimeException e) {
            note("pauseAutoReply: " + e);
        }
    }

    /** Makes sure one tick is scheduled while auto-reply is on, and none while it is off. Any thread. */
    private void ensureAuto(final long firstMs) {
        main.post(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                try {
                    if (!prefs.config().autoReply) {
                        main.removeCallbacks(autoTicker);
                        autoPending = false;
                        return;
                    }
                    keepAlive("auto reply");
                    if (!autoPending) {
                        autoPending = true;
                        main.postDelayed(autoTicker, firstMs);
                    }
                } catch (RuntimeException e) {
                    note("auto reply schedule: " + e);
                }
            }
        });
    }

    /** Main thread. One tick: starts a reply run when due, then schedules the next tick while auto-reply is on. */
    private void onAutoTick() {
        autoPending = false;
        boolean on = true;
        long delay = AUTO_DEFAULT_MS;
        try {
            Config cfg = prefs.config();
            on = cfg.autoReply;
            delay = cfg.intervalMinutes * 60000L;
            if (on) {
                autoRunIfDue(cfg);
            }
        } catch (RuntimeException e) {
            note("auto reply tick: " + e);
        }
        if (on) {
            autoPending = true;
            main.postDelayed(autoTicker, delay);
        }
    }

    /** Main thread. Starts a reply run unless the owner paused it, a task runs, or a limit or the phone blocks it. */
    private void autoRunIfDue(Config cfg) {
        long now = System.currentTimeMillis();
        if (now < prefs.pausedUntil() || busy() || autoRunAlive()) {
            return;
        }
        if ("running".equals(this.bgTest.optString("state"))) {
            return;
        }
        String skip = null;
        if (cfg.apiKey.length() == 0) {
            skip = "أضف مفتاح Claude API أولاً.";
        } else if (keyguardLocked() || screenOff()) {
            skip = "الهاتف مقفل أو شاشته مطفأة. الرد على ماسنجر يحتاج الهاتف مفتوحاً ومستيقظاً، فيُعاد المحاولة لاحقاً.";
        } else if (AgentService.get() == null) {
            skip = noServiceText(this.app);
        } else {
            synchronized (replyLock) {
                if (!replyBudget.canStartRun(now, cfg.dailyTokenBudget)) {
                    skip = "بلغ الاستهلاك اليومي للتوكنات حدّه، فينتظر الرد حتى اليوم التالي.";
                } else if (!replyBudget.canReply(now, cfg.maxRepliesPerHour)) {
                    skip = "بلغ عدد الردود في الساعة حدّه، فينتظر الرد حتى تهدأ الساعة.";
                }
            }
        }
        if (skip != null) {
            skipRun(skip);
            return;
        }
        startAutoRun(cfg);
    }

    /** Logs why a run did not start; the same reason is logged once until a run starts. Main thread. */
    private void skipRun(String reason) {
        if (reason.equals(autoSkipped)) {
            return;
        }
        autoSkipped = reason;
        note("auto reply skipped: " + reason);
        synchronized (replyLock) {
            autoLastSummary = reason;
            addLogLocked("run", "", reason, System.currentTimeMillis());
            saveReplyLocked();
        }
    }

    /** Main thread. Starts the reply run on its own thread, in the same worker slot a user task uses. */
    private void startAutoRun(final Config cfg) {
        autoSkipped = null;
        Thread t = new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                runAutoReply(cfg);
            }
        }, "auto-reply");
        synchronized (this) {
            if (busy()) {
                return;
            }
            autoStop = false;
            autoStopReason = null;
            this.hub.clearStop();
            autoThread = t;
            this.worker = t;
            t.start();
        }
    }

    /** The automatic reply run, on its own thread. Never shows the chat; the result goes to the reply log. */
    private void runAutoReply(Config cfg) {
        Agent.Outcome outcome = new Agent.Outcome();
        StallWatch stall = new StallWatch(false);
        this.tasking = true;
        try {
            note("auto reply run started, keep-alive service: " + KeepAliveService.running() + ", battery unrestricted: " + batteryFree());
            KeepAliveService.setWorking(this.app, true);
            holdAwake(true);
            stall.start();
            outcome = this.agent.run(AUTO_TASK, Agent.REPLY_MODE, cfg);
            note("auto reply run ended: " + outcome.status + " after " + outcome.steps + " steps");
        } catch (Throwable th) {
            note("auto reply crashed: " + th);
            outcome = new Agent.Outcome();
            outcome.status = "error";
            outcome.message = "خطأ غير متوقع: " + th;
        } finally {
            stall.end();
            try {
                finishAutoRun(outcome);
            } catch (RuntimeException e) {
                note("finishAutoRun: " + e);
            }
            Thread.interrupted();
            holdAwake(false);
            KeepAliveService.setWorking(this.app, false);
            this.tasking = false;
            keepAlive("auto reply ended");
        }
    }

    private void finishAutoRun(Agent.Outcome outcome) {
        long now = System.currentTimeMillis();
        String msg = outcome.message == null ? "" : outcome.message;
        String reason = autoStopReason;
        String summary;
        if (reason != null) {
            summary = reason;
        } else if ("done".equals(outcome.status)) {
            summary = msg.length() > 0 ? "انتهت الجولة: " + msg : "انتهت الجولة.";
        } else if ("stopped".equals(outcome.status)) {
            summary = "توقفت الجولة.";
        } else {
            summary = msg.length() > 0 ? "تعذّرت الجولة: " + msg : "تعذّرت الجولة.";
        }
        synchronized (replyLock) {
            replyBudget.addTokens(now, outcome.tokens);
            autoLastRunMs = now;
            autoLastSummary = summary;
            addLogLocked("run", "", summary, now);
            saveReplyLocked();
        }
        note("auto reply: " + summary);
    }

    /** Ends the automatic run that is going, if any. The reason is shown in the reply log. Any thread. */
    private void stopAuto(String reason) {
        Thread t = autoThread;
        if (t == null) {
            return;
        }
        // Set the flag even when the run has not started yet (startAutoRun may be between assigning and starting it).
        autoStopReason = reason;
        autoStop = true;
        if (!t.isAlive()) {
            return;
        }
        t.interrupt();
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                Engine.this.client.cancel();
            }
        }, "cancel-auto").start();
    }

    private synchronized boolean autoRunAlive() {
        Thread t = autoThread;
        return t != null && t == this.worker && t.isAlive();
    }

    private boolean isAutoHere() {
        return Thread.currentThread() == autoThread;
    }

    private void autoEmit(String kind, String text) {
        note("auto reply " + kind + ": " + text);
        if ("step".equals(kind) && text != null) {
            pill(text);
        }
    }

    private boolean screenOff() {
        try {
            PowerManager powerManager = (PowerManager) this.app.getSystemService("power");
            return powerManager != null && !powerManager.isInteractive();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Caller holds replyLock. */
    private void addLogLocked(String kind, String customer, String text, long now) {
        try {
            JSONObject entry = new JSONObject()
                    .put("t", now)
                    .put("kind", kind)
                    .put("customer", clip(customer, 200))
                    .put("text", clip(text, 1000));
            JSONArray next = new JSONArray();
            next.put(entry);
            for (int i = 0; i < replyLog.length() && next.length() < AUTO_LOG_MAX; i++) {
                next.put(replyLog.opt(i));
            }
            replyLog = next;
        } catch (JSONException e) {
            note("reply log: " + e);
        }
    }

    /** Caller holds replyLock. Saves the budget and the log; a failed save is only noted. */
    private void saveReplyLocked() {
        try {
            prefs.saveReplyBudget(replyBudget.toJson().toString());
            prefs.saveReplyLog(replyLog.toString());
        } catch (RuntimeException e) {
            note("save reply state: " + e);
        }
    }

    private static String clip(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() > max ? s.substring(0, max) : s;
    }

    private ReplyBudget loadBudget() {
        try {
            String raw = prefs.replyBudget();
            return new ReplyBudget(raw.length() == 0 ? null : new JSONObject(raw));
        } catch (JSONException e) {
            note("reply budget unreadable, starting fresh: " + e);
            return new ReplyBudget();
        }
    }

    private JSONArray loadLog() {
        try {
            String raw = prefs.replyLog();
            return raw.length() == 0 ? new JSONArray() : new JSONArray(raw);
        } catch (JSONException e) {
            note("reply log unreadable, starting empty: " + e);
            return new JSONArray();
        }
    }

    /** What the auto-reply run reports to: customer notes, sent replies and flags for the owner. */
    private final class AutoSink implements ReplySink {
        @Override // com.phoneagent.app.core.ReplySink
        public CustomerStore customers() {
            return Engine.this.customers;
        }

        @Override // com.phoneagent.app.core.ReplySink
        public void sent(String customer, String text) {
            long now = System.currentTimeMillis();
            int max = prefs.config().maxRepliesPerHour;
            boolean full;
            synchronized (replyLock) {
                replyBudget.recordReply(now);
                addLogLocked("sent", customer, text, now);
                saveReplyLocked();
                full = !replyBudget.canReply(now, max);
            }
            note("auto reply sent to " + customer);
            if (full) {
                // The hourly limit is reached: the run ends after this reply, so the next one waits for the next hour.
                stopAuto("بلغ عدد الردود في الساعة حدّه، فيتوقف الرد حتى تهدأ الساعة.");
            }
        }

        @Override // com.phoneagent.app.core.ReplySink
        public void flag(String customer, String summary) {
            long now = System.currentTimeMillis();
            synchronized (replyLock) {
                addLogLocked("flagged", customer, summary, now);
                saveReplyLocked();
            }
            postNotification(100 + flagNotes.incrementAndGet() % 800,
                    "يحتاج ردّك: " + clip(customer, 100) + " - " + clip(summary, 300));
        }
    }

    private final AtomicInteger flagNotes = new AtomicInteger();
}
