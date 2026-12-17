package com.phoneagent.app.core;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public interface RawNode {
    void bounds(int[] iArr);

    boolean checkable();

    boolean checked();

    RawNode child(int i);

    int childCount();

    String className();

    boolean clickable();

    String desc();

    boolean editable();

    boolean enabled();

    boolean focused();

    Object handle();

    String hint();

    boolean longClickable();

    boolean password();

    boolean scrollable();

    boolean selected();

    String text();

    String viewId();

    boolean visible();
}
