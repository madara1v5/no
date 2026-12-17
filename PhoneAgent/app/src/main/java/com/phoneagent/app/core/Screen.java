package com.phoneagent.app.core;

import java.util.ArrayList;
import java.util.List;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public final class Screen {
    public int keyboardTop;
    public boolean own;
    public int w = 1080;
    public int h = 2400;
    public String pkg = "";
    public String appLabel = "";
    public final List<UiNode> nodes = new ArrayList();

    public UiNode byId(int i) {
        for (UiNode uiNode : this.nodes) {
            if (uiNode.id == i) {
                return uiNode;
            }
        }
        return null;
    }
}
