package com.phoneagent.app.core;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public final class TreeWalker {
    private static final int MAX_DEPTH = 70;
    private static final int MAX_VISIT = 6000;
    private final int h;
    private final int maxNodes;
    private final List<UiNode> out;
    private int visited;
    private final int w;

    private TreeWalker(int i, int i2, List<UiNode> list, int i3) {
        this.w = i;
        this.h = i2;
        this.out = list;
        this.maxNodes = i3;
    }

    public static void collect(RawNode rawNode, int i, int i2, List<UiNode> list, int i3) {
        if (rawNode != null) {
            new TreeWalker(i, i2, list, i3).walk(rawNode, false, 0, "");
        }
    }

    public static String clean(String str, int i) {
        if (str == null) {
            return "";
        }
        String trim = str.replaceAll("\\s+", " ").trim();
        return trim.length() > i ? trim.substring(0, i - 1) + "…" : trim;
    }

    private static String shortClass(RawNode rawNode) {
        String className = rawNode.className();
        if (className == null || className.length() == 0) {
            return "View";
        }
        int lastIndexOf = className.lastIndexOf(46);
        return lastIndexOf >= 0 ? className.substring(lastIndexOf + 1) : className;
    }

    private static boolean actionable(RawNode rawNode) {
        return rawNode.clickable() || rawNode.longClickable() || rawNode.checkable();
    }

    private static String ownLabel(RawNode rawNode) {
        String clean = clean(rawNode.text(), 110);
        if (clean.length() <= 0) {
            String clean2 = clean(rawNode.desc(), 110);
            if (clean2.length() <= 0) {
                return rawNode.editable() ? clean(rawNode.hint(), 110) : "";
            }
            return clean2;
        }
        return clean;
    }

    private void texts(RawNode rawNode, List<String> list, int i) {
        if (i <= MAX_DEPTH) {
            int childCount = rawNode.childCount();
            for (int i2 = 0; i2 < childCount && list.size() <= 9; i2++) {
                RawNode child = rawNode.child(i2);
                if (child != null && !actionable(child) && !child.editable() && !child.scrollable()) {
                    String ownLabel = ownLabel(child);
                    if (ownLabel.length() > 0 && !list.contains(ownLabel)) {
                        list.add(ownLabel);
                    }
                    texts(child, list, i + 1);
                }
            }
        }
    }

    private boolean hasInteractiveChild(RawNode rawNode, int i) {
        if (i > MAX_DEPTH) {
            return false;
        }
        int childCount = rawNode.childCount();
        for (int i2 = 0; i2 < childCount; i2++) {
            RawNode child = rawNode.child(i2);
            if (child != null && (actionable(child) || child.editable() || hasInteractiveChild(child, i + 1))) {
                return true;
            }
        }
        return false;
    }

    private static String viewIdTail(RawNode rawNode) {
        String viewId = rawNode.viewId();
        if (viewId == null) {
            return "";
        }
        int lastIndexOf = viewId.lastIndexOf(47);
        return lastIndexOf >= 0 ? viewId.substring(lastIndexOf + 1) : viewId;
    }

    private void emit(RawNode rawNode, String str, String str2, int[] iArr, List<String> list, String act) {
        if (this.out.size() < this.maxNodes) {
            UiNode uiNode = new UiNode();
            uiNode.id = this.out.size() + 1;
            uiNode.cls = str;
            uiNode.label = clean(str2, 110);
            String viewId = rawNode.viewId();
            if (viewId != null) {
                int lastIndexOf = viewId.lastIndexOf(47);
                if (lastIndexOf >= 0) {
                    viewId = viewId.substring(lastIndexOf + 1);
                }
                uiNode.rid = viewId;
            }
            uiNode.text = rawNode.text() == null ? "" : rawNode.text();
            uiNode.desc = clean(rawNode.desc(), 110);
            uiNode.actLabel = clean(act, 110);
            uiNode.x1 = iArr[0];
            uiNode.y1 = iArr[1];
            uiNode.x2 = iArr[2];
            uiNode.y2 = iArr[3];
            uiNode.editable = rawNode.editable();
            uiNode.scrollable = rawNode.scrollable();
            uiNode.clickable = actionable(rawNode);
            uiNode.flags.addAll(list);
            uiNode.handle = rawNode.handle();
            this.out.add(uiNode);
        }
    }

    private void walk(RawNode rawNode, boolean z, int i, String act) {
        int i2;
        if (rawNode == null || i > MAX_DEPTH) {
            return;
        }
        int i3 = this.visited + 1;
        this.visited = i3;
        if (i3 <= MAX_VISIT) {
            boolean actionable = actionable(rawNode);
            boolean editable = rawNode.editable();
            boolean scrollable = rawNode.scrollable();
            boolean z2 = (actionable || editable || scrollable) ? false : z;
            String childAct = act;
            int[] iArr = new int[4];
            rawNode.bounds(iArr);
            iArr[0] = Math.max(0, iArr[0]);
            iArr[1] = Math.max(0, iArr[1]);
            iArr[2] = Math.min(this.w, iArr[2]);
            iArr[3] = Math.min(this.h, iArr[3]);
            if (rawNode.visible() && iArr[2] > iArr[0] && iArr[3] > iArr[1]) {
                String ownLabel = ownLabel(rawNode);
                if (actionable) {
                    String tail = viewIdTail(rawNode);
                    childAct = ownLabel.length() > 0 ? ownLabel : (tail.length() > 0 ? tail : act);
                }
                String shortClass = shortClass(rawNode);
                ArrayList arrayList = new ArrayList();
                if (rawNode.checkable()) {
                    arrayList.add(rawNode.checked() ? "checked" : "unchecked");
                }
                if (rawNode.selected()) {
                    arrayList.add("selected");
                }
                if (rawNode.focused()) {
                    arrayList.add("focused");
                }
                if (!rawNode.enabled()) {
                    arrayList.add("disabled");
                }
                if (rawNode.password()) {
                    arrayList.add("password");
                }
                if (actionable || editable) {
                    if (!editable) {
                        ArrayList arrayList2 = new ArrayList();
                        texts(rawNode, arrayList2, i);
                        int i4 = 0;
                        Iterator<String> it = arrayList2.iterator();
                        while (true) {
                            i2 = i4;
                            if (!it.hasNext()) {
                                break;
                            } else {
                                i4 = it.next().length() + i2;
                            }
                        }
                        if (!arrayList2.isEmpty() && arrayList2.size() <= 8 && i2 <= 220) {
                            StringBuilder sb = new StringBuilder(ownLabel);
                            for (String str : (java.util.List<String>) arrayList2) {
                                if (!str.equals(ownLabel)) {
                                    if (sb.length() > 0) {
                                        sb.append(" | ");
                                    }
                                    sb.append(str);
                                }
                            }
                            ownLabel = sb.toString();
                            z2 = true;
                        }
                    }
                    if (!(ownLabel.length() == 0 && !editable && !rawNode.checkable() && hasInteractiveChild(rawNode, i))) {
                        if (editable) {
                            arrayList.add("editable");
                        }
                        if (scrollable) {
                            arrayList.add("scrollable");
                        }
                        emit(rawNode, shortClass, ownLabel, iArr, arrayList, act);
                    }
                } else if (scrollable) {
                    arrayList.add("scrollable");
                    emit(rawNode, shortClass, ownLabel, iArr, arrayList, act);
                } else if (ownLabel.length() > 0 && !z) {
                    if ("TextView".equals(shortClass)) {
                        shortClass = "Text";
                    }
                    emit(rawNode, shortClass, ownLabel, iArr, arrayList, act);
                }
            }
            int childCount = rawNode.childCount();
            for (int i5 = 0; i5 < childCount; i5++) {
                walk(rawNode.child(i5), z2, i + 1, childAct);
            }
        }
    }
}
