package com.phoneagent.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.display.DisplayManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PersistableBundle;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.AlarmClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import com.phoneagent.app.Overlay;
import com.phoneagent.app.Prefs;
import com.phoneagent.app.core.Device;
import com.phoneagent.app.core.Guard;
import com.phoneagent.app.core.Screen;
import com.phoneagent.app.core.TreeWalker;
import com.phoneagent.app.core.UiNode;
import java.io.ByteArrayOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public class AgentService extends AccessibilityService implements Device, Prefs.Listener {
    private static final String[] ENTER_NAMES = {"enter", "return", "search", "go", "done", "send", "next", "إدخال", "ادخال", "بحث", "انتقال", "ذهاب", "تم", "إرسال", "ارسال", "التالي"};
    private static volatile AgentService instance;
    private List<String[]> appCache;
    private long appCacheAt;
    private AudioManager audio;
    private ClipboardManager clipboard;
    private Engine engine;
    private volatile long gestureUntil;
    private volatile long lastEvent;
    private Overlay overlay;
    private volatile String shotProblem;
    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread gestureThread;
    private volatile Handler gestureHandler;
    private final ExecutorService shots = Executors.newSingleThreadExecutor();
    private final Map<String, String> labels = new HashMap();
    private volatile int touch = -1;

    public static AgentService get() {
        return instance;
    }

    public Overlay overlay() {
        return this.overlay;
    }

    @Override // android.accessibilityservice.AccessibilityService
    protected void onServiceConnected() {
        super.onServiceConnected();
        this.engine = Engine.get(this);
        this.clipboard = (ClipboardManager) getSystemService("clipboard");
        this.audio = (AudioManager) getSystemService("audio");
        this.overlay = new Overlay(this, this.engine);
        if (this.gestureThread == null) {
            try {
                HandlerThread handlerThread = new HandlerThread("gestures");
                handlerThread.start();
                this.gestureHandler = new Handler(handlerThread.getLooper());
                this.gestureThread = handlerThread;
            } catch (RuntimeException e) {
                Engine.note("gesture thread: " + e);
            }
        }
        instance = this;
        this.engine.prefs.addListener(this);
        applyFlags();
        this.overlay.refresh();
        Engine.note("accessibility service connected");
        this.engine.keepAlive("service connected");
    }

    @Override // com.phoneagent.app.Prefs.Listener
    public void onSettingsChanged() {
        this.main.post(new Runnable() { // from class: com.phoneagent.app.AgentService.1
            @Override // java.lang.Runnable
            public void run() {
                if (AgentService.instance == AgentService.this) {
                    AgentService.this.applyFlags();
                    AgentService.this.overlay.refresh();
                }
            }
        });
    }

    private void applyFlags() {
        try {
            AccessibilityServiceInfo serviceInfo = getServiceInfo();
            if (serviceInfo != null) {
                int i = serviceInfo.flags;
                int i2 = this.engine.prefs.flag("includeAllViews") ? i | 2 : i & (-3);
                if (i2 != serviceInfo.flags) {
                    serviceInfo.flags = i2;
                    setServiceInfo(serviceInfo);
                }
            }
        } catch (RuntimeException e) {
            Engine.note("applyFlags: " + e);
        }
    }

    @Override // android.accessibilityservice.AccessibilityService
    public void onAccessibilityEvent(AccessibilityEvent accessibilityEvent) {
        this.lastEvent = SystemClock.uptimeMillis();
    }

    @Override // android.accessibilityservice.AccessibilityService
    public void onInterrupt() {
    }

    private void shutdown() {
        if (instance == this) {
            instance = null;
        }
        if (this.engine != null) {
            this.engine.prefs.removeListener(this);
            if (this.engine.busy()) {
                this.engine.stop();
            }
            this.engine.keepAlive("service stopped");
        }
        final Overlay overlay = this.overlay;
        if (overlay != null) {
            this.main.post(new Runnable() { // from class: com.phoneagent.app.AgentService.2
                @Override // java.lang.Runnable
                public void run() {
                    overlay.removeAll();
                }
            });
        }
        Engine.note("accessibility service stopped");
    }

    @Override // android.app.Service
    public boolean onUnbind(Intent intent) {
        shutdown();
        return super.onUnbind(intent);
    }

    @Override // android.app.Service
    public void onDestroy() {
        shutdown();
        this.shots.shutdown();
        if (this.gestureThread != null) {
            this.gestureHandler = null;
            this.gestureThread.quitSafely();
        }
        super.onDestroy();
    }

    private void size(Screen screen) {
        DisplayMetrics displayMetrics = new DisplayMetrics();
        try {
            DisplayManager displayManager = (DisplayManager) getSystemService("display");
            Display display = displayManager == null ? null : displayManager.getDisplay(0);
            if (display != null) {
                display.getRealMetrics(displayMetrics);
            }
        } catch (RuntimeException e) {
            Engine.note("size: " + e);
        }
        DisplayMetrics displayMetrics2 = (displayMetrics.widthPixels <= 0 || displayMetrics.heightPixels <= 0) ? getResources().getDisplayMetrics() : displayMetrics;
        screen.w = Math.max(1, displayMetrics2.widthPixels);
        screen.h = Math.max(1, displayMetrics2.heightPixels);
    }

    private String label(String str) {
        if (str == null || str.length() == 0) {
            return "";
        }
        synchronized (this.labels) {
            String str2 = this.labels.get(str);
            if (str2 != null) {
                return str2;
            }
        }
        String str3 = "";
        try {
            PackageManager packageManager = getPackageManager();
            CharSequence applicationLabel = packageManager.getApplicationLabel(packageManager.getApplicationInfo(str, 0));
            if (applicationLabel != null) {
                str3 = applicationLabel.toString();
            }
        } catch (Exception e) {
        }
        if (str3.length() > 0) {
            synchronized (this.labels) {
                this.labels.put(str, str3);
            }
        }
        return str3;
    }

    private AccessibilityNodeInfo activeRoot(List<AccessibilityNodeInfo> list, boolean z) {
        return activeRoot(list, z, null);
    }

    private AccessibilityNodeInfo activeRoot(List<AccessibilityNodeInfo> list, boolean z, Rect rect) {
        AccessibilityNodeInfo accessibilityNodeInfo = null;
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            AccessibilityWindowInfo accessibilityWindowInfo = null;
            if (windows != null) {
                for (AccessibilityWindowInfo accessibilityWindowInfo2 : windows) {
                    if (accessibilityWindowInfo2 != null) {
                        int type = accessibilityWindowInfo2.getType();
                        if (type == 2 && rect != null) {
                            accessibilityWindowInfo2.getBoundsInScreen(rect);
                        }
                        if (type == 1 || type == 3) {
                            if (accessibilityWindowInfo2.isActive() || (accessibilityWindowInfo == null && accessibilityWindowInfo2.isFocused())) {
                                accessibilityWindowInfo = accessibilityWindowInfo2;
                                if (accessibilityWindowInfo2.isActive()) {
                                    break;
                                }
                            }
                        }
                    }
                }
            }
            accessibilityNodeInfo = accessibilityWindowInfo != null ? accessibilityWindowInfo.getRoot() : null;
            if (accessibilityNodeInfo != null && list != null) {
                for (AccessibilityWindowInfo accessibilityWindowInfo3 : windows) {
                    if (accessibilityWindowInfo3 != null && accessibilityWindowInfo3 != accessibilityWindowInfo) {
                        int type2 = accessibilityWindowInfo3.getType();
                        boolean z2 = type2 == 1 && accessibilityWindowInfo3.getLayer() > accessibilityWindowInfo.getLayer();
                        boolean z3 = type2 == 2 && z;
                        if (z2 || z3) {
                            AccessibilityNodeInfo root = accessibilityWindowInfo3.getRoot();
                            if (root != null) {
                                list.add(root);
                            }
                        }
                    }
                }
            }
        } catch (RuntimeException e) {
            Engine.note("getWindows: " + e);
        }
        if (accessibilityNodeInfo == null) {
            try {
                accessibilityNodeInfo = getRootInActiveWindow();
            } catch (RuntimeException e2) {
                Engine.note("rootInActiveWindow: " + e2);
            }
        }
        return accessibilityNodeInfo;
    }

    @Override // com.phoneagent.app.core.Device
    public String foreground() {
        try {
            AccessibilityNodeInfo activeRoot = activeRoot(null, false);
            CharSequence packageName = activeRoot != null ? activeRoot.getPackageName() : null;
            return packageName == null ? "" : packageName.toString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    @Override // com.phoneagent.app.core.Device
    public boolean ownFront() {
        return getPackageName().equals(foreground());
    }

    @Override // com.phoneagent.app.core.Device
    public Screen readScreen(boolean z) {
        Screen screen = new Screen();
        size(screen);
        ArrayList<AccessibilityNodeInfo> arrayList = new ArrayList();
        ArrayList arrayList2 = new ArrayList();
        Rect rect = new Rect();
        AccessibilityNodeInfo activeRoot = activeRoot(arrayList2, z || Build.VERSION.SDK_INT < 30, rect);
        if (activeRoot != null) {
            arrayList.add(activeRoot);
        }
        arrayList.addAll(arrayList2);
        if (rect.top > screen.h / 5 && rect.height() > screen.h / 8) {
            screen.keyboardTop = rect.top;
        }
        String packageName = getPackageName();
        if (activeRoot != null && activeRoot.getPackageName() != null) {
            screen.pkg = activeRoot.getPackageName().toString();
        }
        screen.own = packageName.equals(screen.pkg);
        screen.appLabel = label(screen.pkg);
        if ((screen.appLabel == null || screen.appLabel.length() == 0) && screen.pkg != null && screen.pkg.length() > 0) {
            screen.appLabel = windowTitle(screen.pkg);
        }
        if (!screen.own) {
            for (AccessibilityNodeInfo accessibilityNodeInfo : arrayList) {
                CharSequence packageName2 = accessibilityNodeInfo.getPackageName();
                if (packageName2 == null || !packageName.equals(packageName2.toString())) {
                    try {
                        TreeWalker.collect(new NodeAdapter(accessibilityNodeInfo), screen.w, screen.h, screen.nodes, 400);
                    } catch (RuntimeException e) {
                        Engine.note("walk: " + e);
                    }
                }
            }
        }
        return screen;
    }

    /* Title of the window whose content belongs to pkg; used when the package label is not visible to this app. */
    private String windowTitle(String str) {
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo accessibilityWindowInfo : windows) {
                    if (accessibilityWindowInfo != null) {
                        AccessibilityNodeInfo root = accessibilityWindowInfo.getRoot();
                        CharSequence packageName = root == null ? null : root.getPackageName();
                        if (packageName != null && str.equals(packageName.toString())) {
                            CharSequence title = accessibilityWindowInfo.getTitle();
                            if (title != null && title.toString().trim().length() > 0) {
                                return title.toString().trim();
                            }
                        }
                    }
                }
            }
        } catch (RuntimeException e) {
            Engine.note("window title: " + e);
        }
        return "";
    }

    String probe() {
        Screen screen = new Screen();
        size(screen);
        AccessibilityNodeInfo rootInActiveWindow = getRootInActiveWindow();
        if (rootInActiveWindow == null) {
            return "لا توجد نافذة مقروءة (" + screen.w + "x" + screen.h + ")";
        }
        TreeWalker.collect(new NodeAdapter(rootInActiveWindow), screen.w, screen.h, screen.nodes, 400);
        List<AccessibilityWindowInfo> windows = getWindows();
        return screen.nodes.size() + " عنصراً في " + ((Object) rootInActiveWindow.getPackageName()) + "، " + (windows == null ? 0 : windows.size()) + " نوافذ، الشاشة " + screen.w + "x" + screen.h;
    }

    @Override // com.phoneagent.app.core.Device
    public String screenshotProblem() {
        return this.shotProblem;
    }

    @Override // com.phoneagent.app.core.Device
    public byte[] screenshot(int i, int i2, int i3) {
        if (Build.VERSION.SDK_INT < 30) {
            this.shotProblem = "screenshots need Android 11 or newer";
            return null;
        }
        this.overlay.ghost(true);
        try {
            Thread.sleep(140L);
            byte[] capture = capture(i, i2, i3);
            if (capture == null && "too soon".equals(this.shotProblem)) {
                Thread.sleep(1100L);
                capture = capture(i, i2, i3);
            }
            return capture;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            this.overlay.ghost(false);
        }
    }

    private byte[] capture(final int i, final int i2, final int i3) throws InterruptedException {
        final CountDownLatch countDownLatch = new CountDownLatch(1);
        final byte[][] bArr = new byte[1][];
        this.shotProblem = null;
        try {
            takeScreenshot(0, this.shots, new AccessibilityService.TakeScreenshotCallback() { // from class: com.phoneagent.app.AgentService.3
                @Override // android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
                public void onSuccess(AccessibilityService.ScreenshotResult screenshotResult) {
                    HardwareBuffer hardwareBuffer = null;
                    Bitmap wrapped = null;
                    Bitmap copy = null;
                    Bitmap scaled = null;
                    try {
                        hardwareBuffer = screenshotResult.getHardwareBuffer();
                        wrapped = Bitmap.wrapHardwareBuffer(hardwareBuffer, screenshotResult.getColorSpace());
                        if (wrapped != null) {
                            copy = wrapped.copy(Bitmap.Config.ARGB_8888, false);
                            if (copy != null) {
                                scaled = (copy.getWidth() == i && copy.getHeight() == i2) ? copy : Bitmap.createScaledBitmap(copy, i, i2, true);
                                ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
                                scaled.compress(Bitmap.CompressFormat.JPEG, i3, byteArrayOutputStream);
                                bArr[0] = byteArrayOutputStream.toByteArray();
                            }
                        }
                        if (bArr[0] == null) {
                            AgentService.this.shotProblem = "the screenshot could not be read";
                        }
                    } catch (Throwable th) {
                        AgentService.this.shotProblem = "the screenshot could not be processed";
                        Engine.note("screenshot: " + th);
                    } finally {
                        try {
                            if (scaled != null && scaled != copy) {
                                scaled.recycle();
                            }
                            if (copy != null) {
                                copy.recycle();
                            }
                            if (wrapped != null) {
                                wrapped.recycle();
                            }
                            if (hardwareBuffer != null) {
                                hardwareBuffer.close();
                            }
                        } catch (Throwable th2) {
                        }
                        countDownLatch.countDown();
                    }
                }

                @Override // android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
                public void onFailure(int i4) {
                    if (i4 == 3) {
                        AgentService.this.shotProblem = "too soon";
                    } else if (i4 == 6) {
                        AgentService.this.shotProblem = "this screen does not allow screenshots";
                    } else if (i4 == 2) {
                        AgentService.this.shotProblem = "the accessibility service is not allowed to take screenshots";
                    } else {
                        AgentService.this.shotProblem = "the system refused the screenshot (code " + i4 + ")";
                    }
                    countDownLatch.countDown();
                }
            });
            if (!countDownLatch.await(7L, TimeUnit.SECONDS)) {
                this.shotProblem = "the screenshot timed out";
            }
            return bArr[0];
        } catch (RuntimeException e) {
            this.shotProblem = "the system refused the screenshot";
            Engine.note("takeScreenshot: " + e);
            return null;
        }
    }

    boolean gesturing() {
        return SystemClock.uptimeMillis() < this.gestureUntil;
    }

    private boolean gesture(Path path, long j, int i, int i2, int i3, int i4) {
        boolean z = this.overlay.inTheWay(i, i2) || this.overlay.inTheWay(i3, i4);
        boolean dispatched = false;
        try {
            if (z) {
                this.overlay.ghost(true);
                Thread.sleep(180L);
                this.gestureUntil = SystemClock.uptimeMillis() + j + 600;
            }
            GestureDescription build = new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path, 0L, Math.max(1L, j))).build();
            final CountDownLatch countDownLatch = new CountDownLatch(1);
            final boolean[] zArr = {false};
            if (!dispatchGesture(build, new AccessibilityService.GestureResultCallback() { // from class: com.phoneagent.app.AgentService.4
                @Override // android.accessibilityservice.AccessibilityService.GestureResultCallback
                public void onCompleted(GestureDescription gestureDescription) {
                    zArr[0] = true;
                    countDownLatch.countDown();
                }

                @Override // android.accessibilityservice.AccessibilityService.GestureResultCallback
                public void onCancelled(GestureDescription gestureDescription) {
                    countDownLatch.countDown();
                }
            }, gestureHandler())) {
                return false;
            }
            dispatched = true;
            if (!countDownLatch.await(3000 + j, TimeUnit.MILLISECONDS)) {
                Engine.note("gesture: no result in time, assuming it was delivered");
                return true;
            }
            return zArr[0];
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            // Once dispatched, system_server injects the gesture regardless; reporting failure would make the caller act twice.
            return dispatched;
        } catch (RuntimeException e2) {
            Engine.note("gesture: " + e2);
            return false;
        } finally {
            if (z) {
                this.overlay.ghost(false);
            }
        }
    }

    private Handler gestureHandler() {
        Handler handler = this.gestureHandler;
        return handler != null ? handler : this.main;
    }

    @Override // com.phoneagent.app.core.Device
    public boolean tap(int i, int i2, long j) {
        Path path = new Path();
        path.moveTo(i, i2);
        path.lineTo(i, i2);
        return gesture(path, j, i, i2, i, i2);
    }

    @Override // com.phoneagent.app.core.Device
    public boolean swipe(int i, int i2, int i3, int i4, long j) {
        Path path = new Path();
        path.moveTo(i, i2);
        path.lineTo(i3, i4);
        return gesture(path, j, i, i2, i3, i4);
    }

    @Override // com.phoneagent.app.core.Device
    public int touchWorks() {
        return this.touch;
    }

    String[] handsTest() {
        String[] strArr = {"unknown", "unknown"};
        Overlay.Target addTarget = this.overlay.addTarget();
        if (addTarget == null) {
            return strArr;
        }
        boolean z = false;
        try {
            for (int i = 0; i < 2 && addTarget.touches == 0; i++) {
                if (i > 0) {
                    Thread.sleep(250L);
                }
                z = tap(addTarget.x, addTarget.y, 60L);
                for (int i2 = 0; z && i2 < 10 && addTarget.touches == 0; i2++) {
                    Thread.sleep(60L);
                }
            }
            strArr[0] = addTarget.touches > 0 ? "ok" : z ? "lost" : "refused";
            if (addTarget.touches > 0) {
                this.touch = 1;
            } else if (z) {
                this.touch = 0;
            }
            int i3 = addTarget.clicks;
            AccessibilityNodeInfo accessibilityNodeInfo = null;
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo accessibilityWindowInfo : windows) {
                    if (accessibilityWindowInfo != null && accessibilityWindowInfo.getType() == 4) {
                        AccessibilityNodeInfo root = accessibilityWindowInfo.getRoot();
                        if (root != null && "phone-agent-touch-test".contentEquals(String.valueOf(root.getContentDescription()))) {
                            accessibilityNodeInfo = root;
                        }
                    }
                }
            }
            if (accessibilityNodeInfo != null) {
                boolean performAction = accessibilityNodeInfo.performAction(16);
                for (int i4 = 0; performAction && i4 < 10 && addTarget.clicks == i3; i4++) {
                    Thread.sleep(60L);
                }
                strArr[1] = addTarget.clicks > i3 ? "ok" : performAction ? "lost" : "refused";
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e2) {
            Engine.note("hands test: " + e2);
        } finally {
            this.overlay.dropTarget(addTarget);
        }
        Engine.note("hands test: touch " + strArr[0] + ", click " + strArr[1]);
        return strArr;
    }

    private static AccessibilityNodeInfo clickableAt(AccessibilityNodeInfo accessibilityNodeInfo, int i, int i2, int i3) {
        if (accessibilityNodeInfo == null || i3 > 60 || !accessibilityNodeInfo.isVisibleToUser()) {
            return null;
        }
        Rect rect = new Rect();
        accessibilityNodeInfo.getBoundsInScreen(rect);
        if (!rect.contains(i, i2)) {
            return null;
        }
        for (int childCount = accessibilityNodeInfo.getChildCount() - 1; childCount >= 0; childCount--) {
            AccessibilityNodeInfo clickableAt = clickableAt(accessibilityNodeInfo.getChild(childCount), i, i2, i3 + 1);
            if (clickableAt != null) {
                return clickableAt;
            }
        }
        if (!accessibilityNodeInfo.isClickable()) {
            accessibilityNodeInfo = null;
        }
        return accessibilityNodeInfo;
    }

    @Override // com.phoneagent.app.core.Device
    public boolean clickAt(int i, int i2) {
        try {
            ArrayList arrayList = new ArrayList();
            AccessibilityNodeInfo activeRoot = activeRoot(arrayList, false);
            AccessibilityNodeInfo accessibilityNodeInfo = null;
            for (int size = arrayList.size() - 1; size >= 0 && accessibilityNodeInfo == null; size--) {
                accessibilityNodeInfo = clickableAt((AccessibilityNodeInfo) arrayList.get(size), i, i2, 0);
            }
            if (accessibilityNodeInfo == null) {
                accessibilityNodeInfo = clickableAt(activeRoot, i, i2, 0);
            }
            if (accessibilityNodeInfo != null) {
                if (accessibilityNodeInfo.performAction(16)) {
                    return true;
                }
            }
            return false;
        } catch (RuntimeException e) {
            Engine.note("clickAt: " + e);
            return false;
        }
    }

    @Override // com.phoneagent.app.core.Device
    public boolean click(UiNode uiNode) {
        try {
            AccessibilityNodeInfo accessibilityNodeInfo = (AccessibilityNodeInfo) uiNode.handle;
            for (int i = 0; accessibilityNodeInfo != null && i < 6; i++) {
                if (accessibilityNodeInfo.isClickable()) {
                    return accessibilityNodeInfo.performAction(16);
                }
                accessibilityNodeInfo = accessibilityNodeInfo.getParent();
            }
        } catch (RuntimeException e) {
            Engine.note("click: " + e);
        }
        return false;
    }

    @Override // com.phoneagent.app.core.Device
    public boolean scrollNode(UiNode uiNode, boolean z) {
        try {
            AccessibilityNodeInfo accessibilityNodeInfo = uiNode == null ? null : (AccessibilityNodeInfo) uiNode.handle;
            for (int i = 0; accessibilityNodeInfo != null && i < 4; i++) {
                if (accessibilityNodeInfo.isScrollable()) {
                    return accessibilityNodeInfo.performAction(z ? 4096 : 8192);
                }
                accessibilityNodeInfo = accessibilityNodeInfo.getParent();
            }
        } catch (RuntimeException e) {
            Engine.note("scrollNode: " + e);
        }
        return false;
    }

    private static AccessibilityNodeInfo firstEditable(AccessibilityNodeInfo accessibilityNodeInfo, int i) {
        if (accessibilityNodeInfo == null || i > 12) {
            return null;
        }
        if (!accessibilityNodeInfo.isEditable()) {
            for (int i2 = 0; i2 < accessibilityNodeInfo.getChildCount(); i2++) {
                AccessibilityNodeInfo firstEditable = firstEditable(accessibilityNodeInfo.getChild(i2), i + 1);
                if (firstEditable != null) {
                    return firstEditable;
                }
            }
            return null;
        }
        return accessibilityNodeInfo;
    }

    private static String shown(AccessibilityNodeInfo accessibilityNodeInfo) {
        CharSequence text;
        try {
            accessibilityNodeInfo.refresh();
            if ((Build.VERSION.SDK_INT < 26 || !accessibilityNodeInfo.isShowingHintText()) && (text = accessibilityNodeInfo.getText()) != null) {
                return text.toString();
            }
            return "";
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static boolean changed(AccessibilityNodeInfo accessibilityNodeInfo, String str) throws InterruptedException {
        for (int i = 0; i < 7; i++) {
            if (!shown(accessibilityNodeInfo).equals(str)) {
                return true;
            }
            Thread.sleep(90L);
        }
        return false;
    }

    /* Polls like changed(): replace mode waits for the field to show expected, append mode for it to end with tail. */
    private static boolean shows(AccessibilityNodeInfo accessibilityNodeInfo, String expected, String tail) throws InterruptedException {
        for (int i = 0; i < 7; i++) {
            String shown = shown(accessibilityNodeInfo);
            if (tail != null ? shown.endsWith(tail) : shown.equals(expected)) {
                return true;
            }
            Thread.sleep(90L);
        }
        return false;
    }

    private static final String STILL_OLD = "The field accepted the text but still shows its old content; check the screen, then tap the field and try again or use another way.";

    @Override // com.phoneagent.app.core.Device
    public String setText(UiNode uiNode, String str, boolean z) {
        try {
            AccessibilityNodeInfo firstEditable = (uiNode == null || !(uiNode.handle instanceof AccessibilityNodeInfo)) ? null : firstEditable((AccessibilityNodeInfo) uiNode.handle, 0);
            if (firstEditable == null) {
                // The field may take a moment to gain input focus after a tap.
                AccessibilityNodeInfo focused = null;
                long until = SystemClock.uptimeMillis() + 2000;
                while (true) {
                    focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                    if (focused != null && !focused.refresh()) {
                        focused = null;
                    }
                    if (focused != null && focused.isEditable()) {
                        firstEditable = focused;
                        break;
                    }
                    if (SystemClock.uptimeMillis() >= until) {
                        break;
                    }
                    Thread.sleep(100L);
                }
                if (firstEditable == null) {
                    if (Build.VERSION.SDK_INT >= 33 && Typing33.hasConnection(this) && Typing33.commit(this, str, !z)) {
                        Engine.note("setText: no editable node; typed through the keyboard channel (unverified)");
                        return null;
                    }
                    return focused == null ? "No text field is focused." : "The focused element is not a text field.";
                }
            }
            firstEditable.refresh();
            if (!firstEditable.isEditable()) {
                return "The focused element is not a text field.";
            }
            String shown = shown(firstEditable);
            String str2 = (z ? shown : "") + str;
            boolean z2 = !firstEditable.isPassword() && !str2.equals(shown);
            Bundle bundle = new Bundle();
            bundle.putCharSequence("ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE", str2);
            boolean performAction = firstEditable.performAction(2097152, bundle);
            if (performAction && (!z2 || changed(firstEditable, shown))) {
                return null;
            }
            Engine.note("setText: " + (performAction ? "accepted but the field did not change" : "refused") + "; trying another way");
            if (performAction && z) {
                // Appending again through another channel could duplicate the text if the field only lags.
                return STILL_OLD;
            }
            boolean committed = false;
            if (Build.VERSION.SDK_INT >= 33) {
                firstEditable.performAction(1);
                Typing33.waitForConnection(this, 1000L);
                committed = Typing33.commit(this, str, !z);
                if (committed && (!z2 || changed(firstEditable, shown))) {
                    Engine.note("setText: typed through the input channel");
                    return null;
                }
                Engine.note("setText: input channel did not change the field");
            }
            // Append mode: pasting after a commit that only lags would add the text twice.
            if (performAction || (committed && z)) {
                return STILL_OLD;
            }
            if (this.clipboard != null) {
                ClipData newPlainText = ClipData.newPlainText("text", str);
                try {
                    PersistableBundle persistableBundle = new PersistableBundle();
                    persistableBundle.putBoolean("android.content.extra.IS_SENSITIVE", true);
                    newPlainText.getDescription().setExtras(persistableBundle);
                } catch (RuntimeException e) {
                    Engine.note("setText: clip extras: " + e);
                }
                try {
                    this.clipboard.setPrimaryClip(newPlainText);
                    firstEditable.performAction(1);
                    int length = shown.length();
                    if (length > 0) {
                        // Replace: select the old text so the paste replaces it. Append: put the cursor at the end.
                        Bundle bundle2 = new Bundle();
                        bundle2.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, z ? length : 0);
                        bundle2.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, length);
                        firstEditable.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, bundle2);
                    }
                    if (firstEditable.performAction(32768)) {
                        if (!z2 || shows(firstEditable, str2, z ? str : null)) {
                            Engine.note("setText: pasted");
                            return null;
                        }
                        return "Pasted, but the field now shows: «" + TreeWalker.clean(shown(firstEditable), 60) + "». Check it and fix it.";
                    }
                } finally {
                    if (Build.VERSION.SDK_INT >= 28) {
                        try {
                            this.clipboard.clearPrimaryClip();
                        } catch (RuntimeException e2) {
                        }
                    }
                }
            }
            return "This text field does not accept typed text from the assistant.";
        } catch (InterruptedException e3) {
            Thread.currentThread().interrupt();
            return "Typing was interrupted.";
        } catch (RuntimeException e4) {
            Engine.note("setText: " + e4);
            return "Typing failed (" + e4.getClass().getSimpleName() + ").";
        }
    }

    private static AccessibilityNodeInfo enterKey(AccessibilityNodeInfo accessibilityNodeInfo, int i) {
        if (accessibilityNodeInfo == null || i > 25) {
            return null;
        }
        CharSequence contentDescription = accessibilityNodeInfo.getContentDescription();
        CharSequence text = accessibilityNodeInfo.getText();
        if (contentDescription == null || contentDescription.length() <= 0) {
            contentDescription = text != null ? text : "";
        }
        String lowerCase = contentDescription.toString().trim().toLowerCase(Locale.US);
        if (lowerCase.length() > 0) {
            for (String str : ENTER_NAMES) {
                if (str.equals(lowerCase)) {
                    return accessibilityNodeInfo;
                }
            }
        }
        for (int childCount = accessibilityNodeInfo.getChildCount() - 1; childCount >= 0; childCount--) {
            AccessibilityNodeInfo enterKey = enterKey(accessibilityNodeInfo.getChild(childCount), i + 1);
            if (enterKey != null) {
                return enterKey;
            }
        }
        return null;
    }

    private boolean tapEnterKey() {
        AccessibilityNodeInfo enterKey;
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows == null) {
                return false;
            }
            for (AccessibilityWindowInfo accessibilityWindowInfo : windows) {
                if (accessibilityWindowInfo != null && accessibilityWindowInfo.getType() == 2 && (enterKey = enterKey(accessibilityWindowInfo.getRoot(), 0)) != null) {
                    Rect rect = new Rect();
                    Rect rect2 = new Rect();
                    enterKey.getBoundsInScreen(rect);
                    accessibilityWindowInfo.getBoundsInScreen(rect2);
                    if (!rect.isEmpty() && !(rect.centerY() < rect2.top + (rect2.height() * 0.55f))) {
                        Engine.note("enter: pressing the keyboard's own key");
                        return tap(rect.centerX(), rect.centerY(), 60L);
                    }
                }
            }
        } catch (RuntimeException e) {
            Engine.note("enter key: " + e);
        }
        return false;
    }

    @Override // com.phoneagent.app.core.Device
    public boolean imeEnter() {
        AccessibilityNodeInfo findFocus;
        try {
            if (Build.VERSION.SDK_INT >= 30 && (findFocus = findFocus(1)) != null) {
                if (findFocus.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId())) {
                    return true;
                }
            }
        } catch (RuntimeException e) {
            Engine.note("imeEnter: " + e);
        }
        return tapEnterKey();
    }

    /* 1 = enter sent, 0 = no enter available, 2 = the focused field is multi-line, so nothing was done (enter would only add a new line). */
    public int imeEnterResult() {
        try {
            AccessibilityNodeInfo findFocus = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (findFocus != null && findFocus.isMultiLine()) {
                return 2;
            }
        } catch (RuntimeException e) {
            Engine.note("imeEnterResult: " + e);
        }
        return imeEnter() ? 1 : 0;
    }

    public boolean longClick(UiNode uiNode) {
        try {
            AccessibilityNodeInfo original = uiNode == null ? null : (AccessibilityNodeInfo) uiNode.handle;
            if (original == null) {
                return false;
            }
            AccessibilityNodeInfo accessibilityNodeInfo = original;
            for (int i = 0; accessibilityNodeInfo != null && i < 6; i++) {
                if (accessibilityNodeInfo.isLongClickable()) {
                    return accessibilityNodeInfo.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK);
                }
                accessibilityNodeInfo = accessibilityNodeInfo.getParent();
            }
            return original.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK);
        } catch (RuntimeException e) {
            Engine.note("longClick: " + e);
            return false;
        }
    }

    public String setAlarm(int hour, int minute, String label) {
        if (hour < 0 || hour > 23 || minute < 0 || minute > 59) {
            return "Invalid time; hour must be 0-23 and minute 0-59.";
        }
        Intent intent = new Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, hour).putExtra(AlarmClock.EXTRA_MINUTES, minute).putExtra(AlarmClock.EXTRA_SKIP_UI, true);
        if (label != null && label.trim().length() > 0) {
            intent.putExtra(AlarmClock.EXTRA_MESSAGE, label.trim());
        }
        return startIntent(intent);
    }

    public String setTimer(int seconds, String label) {
        if (seconds < 1) {
            return "Invalid timer length; it must be at least 1 second.";
        }
        Intent intent = new Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds).putExtra(AlarmClock.EXTRA_SKIP_UI, true);
        if (label != null && label.trim().length() > 0) {
            intent.putExtra(AlarmClock.EXTRA_MESSAGE, label.trim());
        }
        return startIntent(intent);
    }

    public String openSettings(String page) {
        String p = page == null ? "" : page.trim().toLowerCase(Locale.US).replace('-', '_').replace(' ', '_');
        String action;
        if ("wifi".equals(p)) {
            action = Settings.ACTION_WIFI_SETTINGS;
        } else if ("bluetooth".equals(p)) {
            action = Settings.ACTION_BLUETOOTH_SETTINGS;
        } else if ("internet".equals(p)) {
            if (Build.VERSION.SDK_INT >= 29) {
                String panel = startIntent(new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY));
                if (panel == null) {
                    return null;
                }
                Engine.note("openSettings: internet panel failed, using wireless settings");
            }
            action = Settings.ACTION_WIRELESS_SETTINGS;
        } else if ("airplane".equals(p)) {
            action = Settings.ACTION_AIRPLANE_MODE_SETTINGS;
        } else if ("display".equals(p)) {
            action = Settings.ACTION_DISPLAY_SETTINGS;
        } else if ("sound".equals(p)) {
            action = Settings.ACTION_SOUND_SETTINGS;
        } else if ("battery".equals(p)) {
            action = Settings.ACTION_BATTERY_SAVER_SETTINGS;
        } else if ("location".equals(p)) {
            action = Settings.ACTION_LOCATION_SOURCE_SETTINGS;
        } else if ("apps".equals(p)) {
            action = Settings.ACTION_APPLICATION_SETTINGS;
        } else if ("date_time".equals(p)) {
            action = Settings.ACTION_DATE_SETTINGS;
        } else if ("main".equals(p)) {
            action = Settings.ACTION_SETTINGS;
        } else {
            return "Unknown settings page.";
        }
        return startIntent(new Intent(action));
    }

    private String startIntent(Intent intent) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            return null;
        } catch (ActivityNotFoundException e) {
            return "No app on this phone handles that; do it through the app's own screens.";
        } catch (RuntimeException e2) {
            Engine.note("startIntent " + intent.getAction() + ": " + e2);
            return "The phone refused to open it (" + e2.getClass().getSimpleName() + ").";
        }
    }

    private void mediaKey(int i) {
        this.audio.dispatchMediaKeyEvent(new KeyEvent(0, i));
        this.audio.dispatchMediaKeyEvent(new KeyEvent(1, i));
    }

    @Override // com.phoneagent.app.core.Device
    public String key(String str) {
        int i = 1;
        try {
            if (!"back".equals(str)) {
                if ("home".equals(str)) {
                    i = 2;
                } else if ("recents".equals(str)) {
                    i = 3;
                } else if ("notifications".equals(str)) {
                    i = 4;
                } else if ("quick_settings".equals(str)) {
                    i = 5;
                } else if ("power_menu".equals(str)) {
                    i = 6;
                } else if ("close_panels".equals(str)) {
                    if (Build.VERSION.SDK_INT >= 31) {
                        i = 15;
                    }
                } else if (!"lock_screen".equals(str)) {
                    i = -1;
                } else {
                    if (Build.VERSION.SDK_INT < 28) {
                        return "Locking the screen needs Android 9 or newer.";
                    }
                    i = 8;
                }
            }
            if (i >= 0) {
                if (performGlobalAction(i)) {
                    return null;
                }
                return "The system did not perform " + str + ".";
            }
            if (this.audio == null) {
                return "Audio control is unavailable.";
            }
            if ("volume_up".equals(str)) {
                this.audio.adjustVolume(1, 1);
            } else if ("volume_down".equals(str)) {
                this.audio.adjustVolume(-1, 1);
            } else if ("mute".equals(str)) {
                this.audio.adjustVolume(AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI);
            } else if ("unmute".equals(str)) {
                this.audio.adjustVolume(AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI);
            } else if ("play_pause".equals(str)) {
                mediaKey(85);
            } else if ("media_next".equals(str)) {
                mediaKey(87);
            } else {
                if (!"media_previous".equals(str)) {
                    return "Unknown key " + str + ".";
                }
                mediaKey(88);
            }
            return null;
        } catch (RuntimeException e) {
            Engine.note("key: " + e);
            return "The key could not be pressed (" + e.getClass().getSimpleName() + ").";
        }
    }

    static List<String[]> launchable(Context context) {
        ArrayList arrayList = new ArrayList();
        try {
            PackageManager packageManager = context.getPackageManager();
            Intent addCategory = new Intent("android.intent.action.MAIN").addCategory("android.intent.category.LAUNCHER");
            HashSet hashSet = new HashSet();
            for (ResolveInfo resolveInfo : packageManager.queryIntentActivities(addCategory, 0)) {
                if (resolveInfo.activityInfo != null) {
                    String str = resolveInfo.activityInfo.packageName;
                    if (!str.equals(context.getPackageName()) && hashSet.add(str)) {
                        CharSequence loadLabel = resolveInfo.loadLabel(packageManager);
                        String[] strArr = new String[2];
                        strArr[0] = loadLabel == null ? str : loadLabel.toString();
                        strArr[1] = str;
                        arrayList.add(strArr);
                    }
                }
            }
            Collections.sort(arrayList, new Comparator<String[]>() { // from class: com.phoneagent.app.AgentService.5
                @Override // java.util.Comparator
                public int compare(String[] strArr2, String[] strArr3) {
                    return strArr2[0].compareToIgnoreCase(strArr3[0]);
                }
            });
        } catch (RuntimeException e) {
            Engine.note("listApps: " + e);
        }
        return arrayList;
    }

    @Override // com.phoneagent.app.core.Device
    public List<String[]> listApps() {
        synchronized (this.labels) {
            if (this.appCache != null && SystemClock.uptimeMillis() - this.appCacheAt < 60000) {
                return this.appCache;
            }
        }
        List<String[]> launchable = launchable(this);
        synchronized (this.labels) {
            this.appCache = launchable;
            this.appCacheAt = SystemClock.uptimeMillis();
        }
        return launchable;
    }

    /* Arabic names (in Guard.normalize form) -> package, or a package-name fragment when it has no dot. */
    private static final Map<String, String[]> APP_ALIASES = new HashMap();

    private static void alias(String str, String... strArr) {
        APP_ALIASES.put(Guard.normalize(str), strArr);
    }

    static {
        alias("واتساب", "com.whatsapp");
        alias("يوتيوب", "com.google.android.youtube");
        alias("تيك توك", "com.zhiliaoapp.musically");
        alias("تيكتوك", "com.zhiliaoapp.musically");
        alias("سناب", "com.snapchat.android");
        alias("سناب شات", "com.snapchat.android");
        alias("انستقرام", "com.instagram.android");
        alias("انستجرام", "com.instagram.android");
        alias("انستغرام", "com.instagram.android");
        alias("فيسبوك", "com.facebook.katana");
        alias("فيس بوك", "com.facebook.katana");
        alias("تويتر", "com.twitter.android");
        alias("اكس", "com.twitter.android");
        alias("تليجرام", "org.telegram.messenger");
        alias("تلغرام", "org.telegram.messenger");
        alias("تيليجرام", "org.telegram.messenger");
        alias("كروم", "com.android.chrome");
        alias("خرائط", "com.google.android.apps.maps");
        alias("خرائط جوجل", "com.google.android.apps.maps");
        alias("جيميل", "com.google.android.gm");
        alias("ساعة", "clock");
        alias("منبه", "clock");
        alias("كاميرا", "camera");
        alias("معرض", "gallery", "photos");
        alias("صور", "gallery", "photos");
    }

    /* Exact, prefix, then contains match of a normalized name against the app labels. */
    private static String[] matchLabel(List<String[]> list, String str, boolean z) {
        for (String[] strArr : list) {
            if (Guard.normalize(strArr[0]).equals(str)) {
                return new String[]{strArr[1], strArr[0]};
            }
        }
        if (!z) {
            return null;
        }
        for (String[] strArr2 : list) {
            if (Guard.normalize(strArr2[0]).startsWith(str)) {
                return new String[]{strArr2[1], strArr2[0]};
            }
        }
        for (String[] strArr3 : list) {
            if (Guard.normalize(strArr3[0]).contains(str)) {
                return new String[]{strArr3[1], strArr3[0]};
            }
        }
        return null;
    }

    private static String[] matchAlias(List<String[]> list, String str) {
        String[] strArr = APP_ALIASES.get(str);
        if (strArr == null) {
            return null;
        }
        for (String str2 : strArr) {
            boolean exact = str2.indexOf('.') >= 0;
            for (String[] strArr2 : list) {
                if (exact ? strArr2[1].equals(str2) : strArr2[1].toLowerCase(Locale.US).contains(str2)) {
                    return new String[]{strArr2[1], strArr2[0]};
                }
            }
        }
        return null;
    }

    @Override // com.phoneagent.app.core.Device
    public String[] resolveApp(String str) {
        String trim = str.trim();
        String normalize = Guard.normalize(trim);
        String lowerCase = trim.toLowerCase(Locale.US);
        List<String[]> listApps = listApps();
        for (String[] strArr : listApps) {
            if (strArr[1].equals(trim)) {
                return new String[]{strArr[1], strArr[0]};
            }
        }
        boolean longEnough = normalize.length() >= 2;
        String[] match = matchLabel(listApps, normalize, longEnough);
        if (match != null) {
            return match;
        }
        if (!longEnough) {
            return null;
        }
        // Arabic speakers often add the article: "اليوتيوب", "الواتساب".
        String stripped = (normalize.startsWith("ال") && normalize.length() - 2 >= 2) ? normalize.substring(2) : null;
        if (stripped != null && (match = matchLabel(listApps, stripped, true)) != null) {
            return match;
        }
        match = matchAlias(listApps, normalize);
        if (match == null && stripped != null) {
            match = matchAlias(listApps, stripped);
        }
        if (match != null) {
            return match;
        }
        String replace = lowerCase.replace(" ", "");
        if (replace.length() >= 3) {
            for (String[] strArr5 : listApps) {
                if (strArr5[1].toLowerCase(Locale.US).contains(replace)) {
                    return new String[]{strArr5[1], strArr5[0]};
                }
            }
        }
        return null;
    }

    @Override // com.phoneagent.app.core.Device
    public String launch(String str) {
        try {
            Intent launchIntentForPackage = getPackageManager().getLaunchIntentForPackage(str);
            if (launchIntentForPackage == null) {
                return "This app has no screen that can be opened.";
            }
            launchIntentForPackage.addFlags(268435456);
            startActivity(launchIntentForPackage);
            return null;
        } catch (RuntimeException e) {
            Engine.note("launch: " + e);
            return "The app could not be opened (" + e.getClass().getSimpleName() + ").";
        }
    }

    @Override // com.phoneagent.app.core.Device
    public String openUrl(String str) {
        try {
            startActivity(new Intent("android.intent.action.VIEW", Uri.parse(str)).addFlags(268435456));
            return null;
        } catch (ActivityNotFoundException e) {
            return "No installed app can open this link.";
        } catch (RuntimeException e2) {
            Engine.note("openUrl: " + e2);
            return "The link could not be opened (" + e2.getClass().getSimpleName() + ").";
        }
    }

    private static int percent(int i, int i2) {
        if (i2 <= 0) {
            return 0;
        }
        return Math.round((i * 100.0f) / i2);
    }

    @Override // com.phoneagent.app.core.Device
    public String deviceInfo() {
        StringBuilder sb = new StringBuilder();
        try {
            sb.append("Time: ").append(new SimpleDateFormat("EEEE yyyy-MM-dd HH:mm", Locale.US).format(new Date())).append('\n');
            BatteryManager batteryManager = (BatteryManager) getSystemService("batterymanager");
            Intent registerReceiver = registerReceiver(null, new IntentFilter("android.intent.action.BATTERY_CHANGED"));
            int intExtra = registerReceiver == null ? 0 : registerReceiver.getIntExtra("plugged", 0);
            if (batteryManager != null) {
                sb.append("Battery: ").append(batteryManager.getIntProperty(4)).append('%').append(intExtra != 0 ? " (charging)" : " (not charging)").append('\n');
            }
            ConnectivityManager connectivityManager = (ConnectivityManager) getSystemService("connectivity");
            String str = "offline";
            if (connectivityManager != null) {
                Network activeNetwork = connectivityManager.getActiveNetwork();
                NetworkCapabilities networkCapabilities = activeNetwork == null ? null : connectivityManager.getNetworkCapabilities(activeNetwork);
                if (networkCapabilities != null) {
                    str = networkCapabilities.hasTransport(1) ? "Wi-Fi" : networkCapabilities.hasTransport(0) ? "mobile data" : "connected";
                }
            }
            sb.append("Network: ").append(str).append('\n');
            if (this.audio != null) {
                sb.append("Volume: media ").append(percent(this.audio.getStreamVolume(3), this.audio.getStreamMaxVolume(3))).append("%, ring ").append(percent(this.audio.getStreamVolume(2), this.audio.getStreamMaxVolume(2))).append("%, alarm ").append(percent(this.audio.getStreamVolume(4), this.audio.getStreamMaxVolume(4))).append("%\n");
                int ringerMode = this.audio.getRingerMode();
                sb.append("Ringer: ").append(ringerMode == 0 ? "silent" : ringerMode == 1 ? "vibrate" : "normal").append('\n');
            }
            StatFs statFs = new StatFs(Environment.getDataDirectory().getPath());
            sb.append("Storage: ").append(String.format(Locale.US, "%.1f", Double.valueOf(statFs.getAvailableBytes() / 1.0E9d))).append(" GB free of ").append(String.format(Locale.US, "%.1f", Double.valueOf(statFs.getTotalBytes() / 1.0E9d))).append(" GB\n");
            Screen screen = new Screen();
            size(screen);
            sb.append("Phone: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(", Android ").append(Build.VERSION.RELEASE).append(", screen ").append(screen.w).append('x').append(screen.h).append('\n');
            sb.append("Language: ").append(Locale.getDefault().toLanguageTag());
        } catch (RuntimeException e) {
            Engine.note("deviceInfo: " + e);
            sb.append("(some details could not be read)");
        }
        return sb.toString();
    }

    @Override // com.phoneagent.app.core.Device
    public String setVolume(String str, int i) {
        int i2;
        if (this.audio == null) {
            return "Audio control is unavailable.";
        }
        if ("ring".equals(str)) {
            i2 = 2;
        } else if ("alarm".equals(str)) {
            i2 = 4;
        } else {
            i2 = "call".equals(str) ? 0 : 3;
        }
        try {
            this.audio.setStreamVolume(i2, Math.round((this.audio.getStreamMaxVolume(i2) * i) / 100.0f), 1);
            return null;
        } catch (SecurityException e) {
            return "The phone refused: Do Not Disturb is on. Change this volume from the quick settings panel instead.";
        } catch (RuntimeException e2) {
            return "The volume could not be changed (" + e2.getClass().getSimpleName() + ").";
        }
    }

    @Override // com.phoneagent.app.core.Device
    public String flashlight(boolean z) {
        try {
            CameraManager cameraManager = (CameraManager) getSystemService("camera");
            if (cameraManager == null) {
                return "The camera service is unavailable.";
            }
            for (String str : cameraManager.getCameraIdList()) {
                Boolean bool = (Boolean) cameraManager.getCameraCharacteristics(str).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (bool != null && bool.booleanValue()) {
                    cameraManager.setTorchMode(str, z);
                    return null;
                }
            }
            return "This phone has no flashlight.";
        } catch (Exception e) {
            Engine.note("flashlight: " + e);
            return "The flashlight could not be switched (" + e.getClass().getSimpleName() + "). Use the quick settings panel instead.";
        }
    }

    @Override // com.phoneagent.app.core.Device
    public void settle(long j, boolean z) throws InterruptedException {
        Thread.sleep(j);
        if (z) {
            long uptimeMillis = SystemClock.uptimeMillis() + 2500;
            while (SystemClock.uptimeMillis() - this.lastEvent < 300 && SystemClock.uptimeMillis() < uptimeMillis) {
                Thread.sleep(60L);
            }
        }
    }
}
