package com.phoneagent.app.core;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public interface Host {
    String ask(String str, String str2) throws InterruptedException;

    void emit(String str, String str2);

    void progress(int i, String str);

    boolean stopped();

    void trace(String str);
}
