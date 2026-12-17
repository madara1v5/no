package com.phoneagent.app.core;

import java.util.List;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public interface Device {
    boolean click(UiNode uiNode);

    boolean clickAt(int i, int i2);

    String deviceInfo();

    String flashlight(boolean z);

    String foreground();

    boolean imeEnter();

    String key(String str);

    String launch(String str);

    List<String[]> listApps();

    String openUrl(String str);

    boolean ownFront();

    Screen readScreen(boolean z);

    String[] resolveApp(String str);

    byte[] screenshot(int i, int i2, int i3);

    String screenshotProblem();

    boolean scrollNode(UiNode uiNode, boolean z);

    String setText(UiNode uiNode, String str, boolean z);

    String setVolume(String str, int i);

    void settle(long j, boolean z) throws InterruptedException;

    boolean swipe(int i, int i2, int i3, int i4, long j);

    boolean tap(int i, int i2, long j);

    int touchWorks();

    // ---- added in 2.3. String methods return null on success, an English error text otherwise.

    /** 1 = enter sent, 0 = no enter available, 2 = focused field is multi-line, nothing was done. */
    default int imeEnterResult() {
        return imeEnter() ? 1 : 0;
    }

    default boolean longClick(UiNode uiNode) {
        return false;
    }

    default String setAlarm(int hour, int minute, String label) {
        return "Setting alarms directly is not available on this phone; use the Clock app.";
    }

    default String setTimer(int seconds, String label) {
        return "Setting timers directly is not available on this phone; use the Clock app.";
    }

    /** page: wifi, bluetooth, internet, airplane, display, sound, battery, location, apps, date_time, main. */
    default String openSettings(String page) {
        return "Opening settings pages directly is not available; open the Settings app.";
    }
}
