package com.phoneagent.app.core;

import java.util.ArrayList;
import java.util.List;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public final class UiNode {
    public boolean clickable;
    public boolean editable;
    public Object handle;
    public int id;
    public boolean scrollable;
    public int x1;
    public int x2;
    public int y1;
    public int y2;
    public String cls = "View";
    public String label = "";
    public String rid = "";
    public String text = "";
    /** Content description (may differ from label when the node also has text). */
    public String desc = "";
    /** Label (or view-id tail) of the nearest actionable ancestor; "" if none. */
    public String actLabel = "";
    public final List<String> flags = new ArrayList();

    public int cx() {
        return (this.x1 + this.x2) / 2;
    }

    public int cy() {
        return (this.y1 + this.y2) / 2;
    }
}
