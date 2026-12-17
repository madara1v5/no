package com.phoneagent.app;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import com.phoneagent.app.core.RawNode;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
final class NodeAdapter implements RawNode {
    private RawNode[] kids;
    private final AccessibilityNodeInfo n;

    NodeAdapter(AccessibilityNodeInfo accessibilityNodeInfo) {
        this.n = accessibilityNodeInfo;
    }

    private static String str(CharSequence charSequence) {
        if (charSequence == null) {
            return null;
        }
        return charSequence.toString();
    }

    @Override // com.phoneagent.app.core.RawNode
    public String className() {
        return str(this.n.getClassName());
    }

    @Override // com.phoneagent.app.core.RawNode
    public String text() {
        if (this.n.isShowingHintText()) {
            return null;
        }
        return str(this.n.getText());
    }

    @Override // com.phoneagent.app.core.RawNode
    public String desc() {
        return str(this.n.getContentDescription());
    }

    @Override // com.phoneagent.app.core.RawNode
    public String hint() {
        return str(this.n.getHintText());
    }

    @Override // com.phoneagent.app.core.RawNode
    public String viewId() {
        return this.n.getViewIdResourceName();
    }

    @Override // com.phoneagent.app.core.RawNode
    public void bounds(int[] iArr) {
        Rect rect = new Rect();
        this.n.getBoundsInScreen(rect);
        iArr[0] = rect.left;
        iArr[1] = rect.top;
        iArr[2] = rect.right;
        iArr[3] = rect.bottom;
    }

    @Override // com.phoneagent.app.core.RawNode
    public boolean clickable() {
        return this.n.isClickable();
    }

    @Override // com.phoneagent.app.core.RawNode
    public boolean longClickable() {
        return this.n.isLongClickable();
    }

    @Override // com.phoneagent.app.core.RawNode
    public boolean checkable() {
        return this.n.isCheckable();
    }

    @Override // com.phoneagent.app.core.RawNode
    public boolean checked() {
        return this.n.isChecked();
    }

    @Override // com.phoneagent.app.core.RawNode
    public boolean editable() {
        return this.n.isEditable();
    }

    @Override // com.phoneagent.app.core.RawNode
    public boolean scrollable() {
        return this.n.isScrollable();
    }

    @Override // com.phoneagent.app.core.RawNode
    public boolean selected() {
        return this.n.isSelected();
    }

    @Override // com.phoneagent.app.core.RawNode
    public boolean focused() {
        return this.n.isFocused();
    }

    @Override // com.phoneagent.app.core.RawNode
    public boolean enabled() {
        return this.n.isEnabled();
    }

    @Override // com.phoneagent.app.core.RawNode
    public boolean password() {
        return this.n.isPassword();
    }

    @Override // com.phoneagent.app.core.RawNode
    public boolean visible() {
        return this.n.isVisibleToUser();
    }

    @Override // com.phoneagent.app.core.RawNode
    public int childCount() {
        if (this.kids == null) {
            this.kids = new RawNode[Math.max(0, this.n.getChildCount())];
        }
        return this.kids.length;
    }

    @Override // com.phoneagent.app.core.RawNode
    public RawNode child(int i) {
        if (this.kids == null) {
            childCount();
        }
        if (i < 0 || i >= this.kids.length) {
            return null;
        }
        if (this.kids[i] == null) {
            try {
                AccessibilityNodeInfo child = this.n.getChild(i);
                if (child != null) {
                    this.kids[i] = new NodeAdapter(child);
                }
            } catch (RuntimeException e) {
                return null;
            }
        }
        return this.kids[i];
    }

    @Override // com.phoneagent.app.core.RawNode
    public Object handle() {
        return this.n;
    }
}
