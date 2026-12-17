package com.phoneagent.app.core;

import com.phoneagent.app.core.ClaudeClient;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public final class Agent {
    private static final int BUDGET_TOP = 20000;
    private static final String FINISH = "If every part of the request is finished and you saw the result on the screen, call `done` with your report. If anything is left, carry on with the next action now.";
    private static final int KEEP_MAX = 8;
    private static final int KEEP_MIN = 3;
    private static final int MAX_ELEMENTS = 160;
    private static final String NUDGE = "Continue with the task: call the next tool, or call `done` with your report if it is finished.";
    /** Mode of the away auto-reply runs (Messenger replies); any other mode is the owner's own task. */
    public static final String REPLY_MODE = "reply";
    private static final String NO_ONE_ANSWERS = "No one can answer now. Call flag_for_owner for this customer instead, then continue.";
    private static final String REFUSED_IN_REPLY = "Refused in auto-reply mode: this needs the owner. Call flag_for_owner for this customer instead, then continue.";
    private Config cfg;
    private final ClaudeClient client;
    private final Device device;
    private final Host host;
    private volatile boolean launchBlocked;
    private boolean poisoned;
    private int steps;
    private int tokensIn;
    private int tokensOut;
    private boolean toldReturn;
    private boolean touched;
    private int waitStreak;
    private final List<JSONObject> messages = new ArrayList();
    private final List<Obs> obs = new ArrayList();
    private final List<JSONObject> tasks = new ArrayList();
    private final JSONArray tools = Prompts.tools();
    private final JSONArray replyTools = Prompts.replyTools();
    private volatile ReplySink replySink;
    private boolean replyMode;
    private boolean refusedForOwner;
    private Screen screen = new Screen();
    private double scale = 1.0d;
    private String lastApp = "";
    private String lastSystem;
    private static final Set<String> GENERIC_OK = new HashSet<String>(Arrays.asList("ok", "okay", "yes", "confirm", "continue", "proceed", "next", "submit", "agree", "accept", "done", "نعم", "موافق", "اوافق", "حسنا", "تاكيد", "اكد", "متابعه", "استمرار", "التالي", "تم", "قبول"));
    private final ClaudeClient.Listener listener = new ClaudeClient.Listener() { // from class: com.phoneagent.app.core.Agent.1
        @Override // com.phoneagent.app.core.ClaudeClient.Listener
        public void waiting(String str) {
            Agent.this.host.progress(Agent.this.steps, str);
        }

        @Override // com.phoneagent.app.core.ClaudeClient.Listener
        public void trace(String str) {
            Agent.this.host.trace(str);
        }
    };

    public static final class Outcome {
        public boolean stay;
        public int steps;
        public int tokens;
        public boolean touched;
        public String status = "error";
        public String message = "";
    }

    public static final class Problem extends RuntimeException {
        public Problem(String str) {
            super(str);
        }
    }

    private static final class Obs {
        final List<JSONObject> blocks;
        JSONArray container;

        private Obs() {
            this.blocks = new ArrayList();
        }
    }

    /** The owner's own conversation, set aside while an auto-reply run works on a fresh one. */
    private static final class Kept {
        final List<JSONObject> messages;
        final List<Obs> obs;
        final List<JSONObject> tasks;
        final String lastSystem;

        Kept(List<JSONObject> messages, List<Obs> obs, List<JSONObject> tasks, String lastSystem) {
            this.messages = messages;
            this.obs = obs;
            this.tasks = tasks;
            this.lastSystem = lastSystem;
        }
    }

    private static final class Result {
        boolean acted;
        boolean done;
        boolean error;
        boolean image;
        String message;
        boolean observe;
        boolean stay;
        String text;

        private Result() {
            this.text = "ok";
            this.observe = true;
        }
    }

    public Agent(Device device, Host host, ClaudeClient claudeClient) {
        this.device = device;
        this.host = host;
        this.client = claudeClient;
    }

    public synchronized void reset() {
        this.messages.clear();
        this.obs.clear();
        this.tasks.clear();
        this.lastSystem = null;
    }

    public int historySize() {
        return this.messages.size();
    }

    /** Where the reply mode stores notes, flags and sent replies. Safe to call from any thread; never blocks. */
    public void setReplySink(ReplySink sink) {
        this.replySink = sink;
    }

    public boolean launchBlocked() {
        return this.launchBlocked;
    }

    private static JSONObject textBlock(String str) {
        try {
            JSONObject put = new JSONObject().put("type", "text");
            if (str == null || str.length() == 0) {
                str = "ok";
            }
            return put.put("text", str);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JSONObject message(String str, JSONArray jSONArray) {
        try {
            return new JSONObject().put("role", str).put("content", jSONArray);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String shorten(String str, int i) {
        return TreeWalker.clean(str, i);
    }

    private static Result ok(String str) {
        Result result = new Result();
        result.text = str;
        return result;
    }

    private static Result info(String str) {
        Result ok = ok(str);
        ok.observe = false;
        return ok;
    }

    private static Result fail(String str, boolean z) {
        Result result = new Result();
        result.text = str;
        result.error = true;
        result.observe = z;
        return result;
    }

    private static String stack(Throwable th) {
        StringBuilder sb = new StringBuilder(String.valueOf(th));
        StackTraceElement[] stackTrace = th.getStackTrace();
        for (int i = 0; stackTrace != null && i < stackTrace.length && i < 6; i++) {
            sb.append(" < ").append(stackTrace[i].getClassName()).append('.').append(stackTrace[i].getMethodName()).append(':').append(stackTrace[i].getLineNumber());
        }
        return sb.toString();
    }

    private static String brief(String str, JSONObject jSONObject) {
        String str2;
        if ("type_text".equals(str)) {
            str2 = "{text: " + jSONObject.optString("text", "").length() + " chars" + (has(jSONObject, "element_id") ? ", element_id: " + jSONObject.opt("element_id") : "") + "}";
        } else if ("ask_user".equals(str) || "done".equals(str)) {
            str2 = "{…}";
        } else {
            str2 = jSONObject.toString();
        }
        return str + " " + shorten(str2, 120);
    }

    private String foreground() {
        String foreground = this.device.foreground();
        return foreground == null ? "" : foreground;
    }

    private void checkStop() throws InterruptedException {
        if (this.host.stopped() || Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
    }

    private boolean blocked(String str) {
        return str != null && str.length() > 0 && this.cfg.blockedApps.contains(str);
    }

    private void updateScale(Screen screen) {
        this.scale = Math.min(1.0d, this.cfg.imageSide / Math.max(Math.max(screen.w, screen.h), 1));
    }

    private int vw() {
        return Math.max(1, (int) Math.round(this.screen.w * this.scale));
    }

    private int vh() {
        return Math.max(1, (int) Math.round(this.screen.h * this.scale));
    }

    private int[] toReal(double d, double d2) {
        return new int[]{Math.max(0, Math.min(this.screen.w - 1, (int) Math.round(d / this.scale))), Math.max(0, Math.min(this.screen.h - 1, (int) Math.round(d2 / this.scale)))};
    }

    private String render(Screen screen) {
        StringBuilder sb = new StringBuilder("App: ");
        if (screen.appLabel.length() > 0) {
            sb.append(screen.appLabel).append(" (").append(screen.pkg).append(")");
        } else {
            sb.append(screen.pkg.length() > 0 ? screen.pkg : "?");
        }
        sb.append(" | coordinate space ").append(vw()).append("x").append(vh());
        int min = Math.min(screen.nodes.size(), MAX_ELEMENTS);
        List<UiNode> shown = screen.nodes;
        boolean controlsOmitted = false;
        if (screen.nodes.size() > MAX_ELEMENTS) {
            // keep controls (bottom bars, input boxes, popups) ahead of plain text; ids stay as they are
            shown = new ArrayList<UiNode>();
            boolean[] picked = new boolean[screen.nodes.size()];
            for (int i = 0; i < screen.nodes.size(); i++) {
                UiNode n = screen.nodes.get(i);
                if (n.clickable || n.editable || n.scrollable || n.flags.contains("checked") || n.flags.contains("unchecked")) {
                    if (shown.size() < MAX_ELEMENTS) {
                        picked[i] = true;
                        shown.add(n);
                    } else {
                        controlsOmitted = true;
                    }
                }
            }
            for (int i = 0; i < screen.nodes.size() && shown.size() < MAX_ELEMENTS; i++) {
                if (!picked[i]) {
                    shown.add(screen.nodes.get(i));
                }
            }
            Collections.sort(shown, new Comparator<UiNode>() {
                @Override
                public int compare(UiNode a, UiNode b) {
                    return a.id < b.id ? -1 : a.id == b.id ? 0 : 1;
                }
            });
        }
        for (int i = 0; i < min; i++) {
            UiNode uiNode = shown.get(i);
            sb.append("\n[").append(uiNode.id).append("] ").append(uiNode.cls);
            if (uiNode.label.length() > 0) {
                sb.append(" \"").append(uiNode.label).append('\"');
            } else if (uiNode.rid.length() > 0) {
                sb.append(" id=").append(uiNode.rid);
            }
            sb.append(" (").append((int) Math.round(uiNode.cx() * this.scale)).append(',').append((int) Math.round(uiNode.cy() * this.scale)).append(')');
            int i2 = 0;
            while (i2 < uiNode.flags.size()) {
                sb.append(i2 == 0 ? " " : ",").append(uiNode.flags.get(i2));
                i2++;
            }
            if (screen.keyboardTop > 0 && uiNode.cy() >= screen.keyboardTop) {
                sb.append(uiNode.flags.isEmpty() ? " " : ",").append("under_keyboard");
            }
        }
        if (screen.nodes.size() > min) {
            sb.append("\n... ").append(screen.nodes.size() - min).append(controlsOmitted ? " more elements not listed; scroll, or take a screenshot." : " plain text items not listed; take a screenshot to read them.");
        }
        if (min == 0) {
            sb.append("\n(no elements)");
        }
        if (screen.keyboardTop > 0) {
            sb.append("\nThe on-screen keyboard is open and covers everything below y=").append((int) Math.round(screen.keyboardTop * this.scale)).append(". A tap there presses a key, not the app.");
        }
        return sb.toString();
    }

    private boolean goBack() throws InterruptedException {
        if (this.lastApp.length() == 0 || blocked(this.lastApp) || this.device.launch(this.lastApp) != null) {
            return false;
        }
        String waitFront = waitFront(this.lastApp, 2500L);
        this.host.trace("this app's own screen was in front during the task; reopened " + this.lastApp + ", front is now " + (waitFront.length() > 0 ? waitFront : "?"));
        if (!waitFront.equals(this.lastApp)) {
            return false;
        }
        if (!this.toldReturn) {
            this.toldReturn = true;
            this.host.emit("info", "ظهرت شاشة «مساعد الهاتف» أثناء المهمة، فأعاد المساعد التطبيق الذي يعمل عليه إلى الواجهة. اتركه في الواجهة حتى تنتهي المهمة.");
        }
        return true;
    }

    private void observe(JSONArray jSONArray, Obs obs, boolean z) throws InterruptedException {
        String render;
        JSONObject jSONObject;
        Screen readScreen = this.device.readScreen(this.cfg.includeKeyboard);
        for (int i = 0; i < KEEP_MIN && readScreen.own; i++) {
            this.device.settle(400L, false);
            readScreen = this.device.readScreen(this.cfg.includeKeyboard);
        }
        if (readScreen.own && goBack()) {
            this.device.settle(this.cfg.settleMs, this.cfg.waitIdle);
            readScreen = this.device.readScreen(this.cfg.includeKeyboard);
        }
        this.screen = readScreen;
        if (!readScreen.own && readScreen.pkg.length() > 0) {
            this.lastApp = readScreen.pkg;
        }
        updateScale(readScreen);
        boolean blocked = blocked(readScreen.pkg);
        if (readScreen.own) {
            render = "(Phone Agent's own window is in front. It is not part of the task; do not interact with it.)";
        } else if (blocked) {
            render = "App " + readScreen.pkg + " is blocked by the user. Leave it now (press_key home). You cannot act inside it.";
        } else {
            render = render(readScreen);
        }
        boolean equals = "never".equals(this.cfg.shotMode);
        JSONObject jSONObject2 = null;
        if ((equals || readScreen.own || blocked || (!z && !"always".equals(this.cfg.shotMode) && readScreen.nodes.size() >= KEEP_MIN)) ? false : true) {
            byte[] screenshot = this.device.screenshot(vw(), vh(), this.cfg.jpegQuality);
            if (screenshot != null && screenshot.length > 0) {
                try {
                    jSONObject = new JSONObject().put("type", "image").put("source", new JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", Base64.getEncoder().encodeToString(screenshot)));
                    render = render + "\nScreenshot attached (" + vw() + "x" + vh() + "). Tap/swipe coordinates use this pixel space.";
                } catch (JSONException e) {
                    throw new IllegalStateException(e);
                }
            } else {
                String screenshotProblem = this.device.screenshotProblem();
                render = render + "\n(Screenshot unavailable" + (screenshotProblem != null ? ": " + screenshotProblem : "") + ".)";
                jSONObject = null;
            }
            jSONObject2 = jSONObject;
        } else if (z && equals) {
            render = render + "\n(Screenshots are turned off by the user. Work from the element list.)";
        }
        JSONObject textBlock = textBlock("Current screen:\n" + render);
        jSONArray.put(textBlock);
        obs.blocks.add(textBlock);
        if (jSONObject2 != null) {
            jSONArray.put(jSONObject2);
            obs.blocks.add(jSONObject2);
        }
    }

    private void trim() {
        boolean removed = false;
        while (true) {
            if (this.tasks.size() > 4 || (this.tasks.size() > 1 && this.messages.size() > 90)) {
                this.tasks.remove(0);
                JSONObject jSONObject = this.tasks.get(0);
                int i = 0;
                while (true) {
                    if (i >= this.messages.size()) {
                        i = 0;
                        break;
                    } else if (this.messages.get(i) == jSONObject) {
                        break;
                    } else {
                        i++;
                    }
                }
                for (int i2 = 0; i2 < i; i2++) {
                    this.messages.remove(0);
                    removed = true;
                }
            } else {
                if (removed) {
                    stripThinking();
                }
                return;
            }
        }
    }

    /* Any edit of earlier history invalidates every later thinking block (the API rejects them with a 400).
       Removing all thinking blocks is an allowed edit, so do that whenever history is edited. */
    private void stripThinking() {
        for (JSONObject jSONObject : this.messages) {
            if ("assistant".equals(jSONObject.optString("role"))) {
                JSONArray optJSONArray = jSONObject.optJSONArray("content");
                if (optJSONArray != null) {
                    for (int k = optJSONArray.length() - 1; k >= 0; k--) {
                        JSONObject optJSONObject = optJSONArray.optJSONObject(k);
                        String optString = optJSONObject == null ? "" : optJSONObject.optString("type");
                        if ("thinking".equals(optString) || "redacted_thinking".equals(optString)) {
                            optJSONArray.remove(k);
                        }
                    }
                    if (optJSONArray.length() == 0) {
                        optJSONArray.put(textBlock("(no reply)"));
                    }
                }
            }
        }
    }

    private void prune() {
        if (this.obs.size() > KEEP_MAX) {
            int size = this.obs.size() - 3;
            for (int i = 0; i < size; i++) {
                blank(this.obs.remove(0));
            }
            if (size > 0) {
                stripThinking();
            }
        }
    }

    private static void blank(Obs obs) {
        for (JSONObject jSONObject : obs.blocks) {
            if ("image".equals(jSONObject.optString("type"))) {
                for (int length = obs.container.length() - 1; length >= 0; length--) {
                    if (obs.container.opt(length) == jSONObject) {
                        obs.container.remove(length);
                    }
                }
            } else {
                try {
                    jSONObject.put("text", "[older screen omitted]");
                } catch (JSONException e) {
                }
            }
        }
    }

    private void syncObs() {
        IdentityHashMap identityHashMap = new IdentityHashMap();
        Iterator<JSONObject> it = this.messages.iterator();
        while (it.hasNext()) {
            JSONArray optJSONArray = it.next().optJSONArray("content");
            if (optJSONArray != null) {
                identityHashMap.put(optJSONArray, Boolean.TRUE);
                for (int i = 0; i < optJSONArray.length(); i++) {
                    JSONObject optJSONObject = optJSONArray.optJSONObject(i);
                    JSONArray optJSONArray2 = optJSONObject == null ? null : optJSONObject.optJSONArray("content");
                    if (optJSONArray2 != null) {
                        identityHashMap.put(optJSONArray2, Boolean.TRUE);
                    }
                }
            }
        }
        for (int size = this.obs.size() - 1; size >= 0; size--) {
            if (!identityHashMap.containsKey(this.obs.get(size).container)) {
                this.obs.remove(size);
            }
        }
    }

    private void dropOlderTasks() {
        if (!this.tasks.isEmpty()) {
            JSONObject jSONObject = this.tasks.get(this.tasks.size() - 1);
            int i = 0;
            while (true) {
                if (i >= this.messages.size()) {
                    i = 0;
                    break;
                } else if (this.messages.get(i) == jSONObject) {
                    break;
                } else {
                    i++;
                }
            }
            for (int i2 = 0; i2 < i; i2++) {
                this.messages.remove(0);
            }
            this.tasks.clear();
            this.tasks.add(jSONObject);
            syncObs();
            stripThinking();
        }
    }

    private void slim() {
        dropOlderTasks();
        while (this.obs.size() > 1) {
            blank(this.obs.remove(0));
        }
        stripThinking();
        this.host.trace("history slimmed to " + this.messages.size() + " messages");
    }

    private void addAssistant(JSONArray jSONArray) {
        JSONArray jSONArray2 = null;
        JSONObject jSONObject = this.messages.isEmpty() ? null : this.messages.get(this.messages.size() - 1);
        if (jSONObject != null && "assistant".equals(jSONObject.optString("role"))) {
            jSONArray2 = jSONObject.optJSONArray("content");
        }
        if (jSONArray2 == null) {
            this.messages.add(message("assistant", jSONArray));
            return;
        }
        for (int i = 0; i < jSONArray.length(); i++) {
            jSONArray2.put(jSONArray.opt(i));
        }
    }

    private void seal(String str) {
        if (!this.messages.isEmpty() && "user".equals(this.messages.get(this.messages.size() - 1).optString("role"))) {
            this.messages.add(message("assistant", new JSONArray().put(textBlock(str))));
        }
    }

    private boolean confirm(String str) throws InterruptedException {
        if (this.replyMode) {
            this.refusedForOwner = true;
            return false;
        }
        boolean z = !this.device.ownFront();
        String ask = this.host.ask(str, "confirm");
        if (ask == null) {
            throw new InterruptedException();
        }
        if (z) {
            for (int i = 0; i < 10 && this.device.ownFront(); i++) {
                this.device.settle(250L, false);
            }
        }
        return "yes".equals(ask);
    }

    private Result gate(String str) throws InterruptedException {
        if (this.replyMode) {
            // "Confirm every step" waits for the owner, who is away: refuse it like the Guard confirmations.
            if ("every".equals(this.cfg.confirmMode)) {
                this.refusedForOwner = true;
                return fail("Refused in auto-reply mode: this needs the owner.", false);
            }
            return null;
        }
        if ("every".equals(this.cfg.confirmMode) && !confirm("سينفّذ المساعد الخطوة التالية:\n" + str + "\nهل توافق؟")) {
            return fail("The user declined this step. Do not retry it; ask what they want instead, or call done.", false);
        }
        return null;
    }

    private Result blockedHere() {
        if (blocked(this.screen.pkg)) {
            return fail("App " + this.screen.pkg + " is blocked by the user. You cannot act inside it. Leave it with press_key home.", false);
        }
        return null;
    }

    private Result ownHere() throws InterruptedException {
        if (!this.device.ownFront()) {
            return null;
        }
        if (goBack()) {
            this.device.settle(400L, false);
            return null;
        }
        return fail("Phone Agent's own window is in front; it is not part of the task. Open the app you need with open_app, or press_key home first.", true);
    }

    private static String signature(Screen screen) {
        StringBuilder append = new StringBuilder(screen.pkg).append(screen.own ? "|own" : "").append(screen.keyboardTop > 0 ? "|kb" : "");
        for (UiNode uiNode : screen.nodes) {
            append.append('|').append(uiNode.cls).append(':').append(uiNode.label).append(':').append(uiNode.flags).append(':').append(uiNode.x1).append(',').append(uiNode.y1).append(',').append(uiNode.x2).append(',').append(uiNode.y2);
        }
        return screen.nodes.size() + "/" + append.toString().hashCode();
    }

    private UiNode element(JSONObject jSONObject) {
        if (!jSONObject.has("element_id") || jSONObject.isNull("element_id")) {
            return null;
        }
        return this.screen.byId(jSONObject.optInt("element_id", -1));
    }

    private static boolean has(JSONObject jSONObject, String str) {
        return jSONObject.has(str) && !jSONObject.isNull(str);
    }

    private Result exec(String str, JSONObject jSONObject) throws InterruptedException {
        if (!this.replyMode) {
            return execTool(str, jSONObject);
        }
        if ("ask_user".equals(str)) {
            return fail(NO_ONE_ANSWERS, false);
        }
        this.waitStreak = 0;
        Result own = replyTool(str, jSONObject);
        if (own != null) {
            return own;
        }
        this.refusedForOwner = false;
        Result result = execTool(str, jSONObject);
        if (this.refusedForOwner) {
            this.refusedForOwner = false;
            return fail(REFUSED_IN_REPLY, false);
        }
        return result;
    }

    /** The four customer tools of the reply mode; null for any other tool name. Never blocks on the user. */
    private Result replyTool(String name, JSONObject in) {
        if (!"remember_customer".equals(name) && !"recall_customer".equals(name) && !"log_reply".equals(name) && !"flag_for_owner".equals(name)) {
            return null;
        }
        String customer = cut(in.optString("customer", "").trim(), 100);
        if (customer.length() == 0) {
            return fail("The customer name is required.", false);
        }
        ReplySink s = this.replySink;
        try {
            if ("remember_customer".equals(name)) {
                String note = cut(in.optString("note", "").trim(), 300);
                if (s != null && note.length() > 0) {
                    s.customers().remember(customer, note);
                }
                return info("Noted.");
            }
            if ("recall_customer".equals(name)) {
                String notes = s == null ? "" : s.customers().recall(customer);
                return info(notes.length() == 0 ? "No notes about this customer yet." : "Notes about this customer:\n" + notes);
            }
            if ("log_reply".equals(name)) {
                String text = cut(in.optString("text", "").trim(), 2000);
                if (text.length() == 0) {
                    return fail("The text of the reply is required.", false);
                }
                if (s != null) {
                    s.sent(customer, text);
                }
                return info("Logged the reply to " + customer + ".");
            }
            String summary = cut(in.optString("summary", "").trim(), 300);
            if (s != null) {
                s.flag(customer, summary);
            }
            return info("Flagged for the owner. Tell the customer that a team member will follow up soon.");
        } catch (RuntimeException e) {
            this.host.trace("reply store failed: " + stack(e));
            return fail("The note could not be saved. Carry on with the reply.", false);
        }
    }

    private static String cut(String str, int max) {
        return str.length() > max ? str.substring(0, max) : str;
    }

    private Result execTool(String str, JSONObject jSONObject) throws InterruptedException {
        if (!"wait".equals(str)) {
            this.waitStreak = 0;
        }
        if ("tap".equals(str)) {
            return tap(jSONObject);
        }
        if ("type_text".equals(str)) {
            return typeText(jSONObject);
        }
        if ("scroll".equals(str)) {
            return scroll(jSONObject);
        }
        if ("swipe".equals(str)) {
            return swipe(jSONObject);
        }
        if ("press_key".equals(str)) {
            return pressKey(jSONObject);
        }
        if ("open_app".equals(str)) {
            return openApp(jSONObject);
        }
        if ("list_apps".equals(str)) {
            return listApps(jSONObject);
        }
        if ("open_url".equals(str)) {
            return openUrl(jSONObject);
        }
        if ("screenshot".equals(str)) {
            this.host.emit("step", "النظر إلى الشاشة");
            Result ok = ok("Screenshot requested.");
            ok.image = true;
            return ok;
        }
        if ("wait".equals(str)) {
            this.waitStreak++;
            if (this.waitStreak > 5) {
                throw new Problem("انتظرتُ عدة مرات والشاشة لم تتغيّر، فتوقفتُ حتى لا أهدر الوقت والاستهلاك. أعد المحاولة، أو افتح المحادثة بنفسك ثم أعطني الأمر.");
            }
            double max = Math.max(0.3d, Math.min(10.0d, jSONObject.optDouble("seconds", 2.0d)));
            this.host.emit("step", "انتظار " + trimNumber(max) + " ث");
            Thread.sleep((long) (1000.0d * max));
            String note = this.waitStreak >= 3
                    ? " You have waited several times in a row and the screen has not changed. Stop waiting. Act on what is on the screen now (tap, type, send), or call done and say what blocked you. Status banners such as 'Waiting for network' do not block the app."
                    : "";
            return ok("Waited " + trimNumber(max) + " seconds." + note);
        }
        if ("device_info".equals(str)) {
            this.host.emit("step", "قراءة حالة الهاتف");
            return info(this.device.deviceInfo());
        }
        if ("set_volume".equals(str)) {
            String optString = jSONObject.optString("stream", "media");
            int max2 = Math.max(0, Math.min(100, jSONObject.optInt("percent", 50)));
            Result gate = gate("ضبط الصوت (" + optString + ") على " + max2 + "%");
            if (gate == null) {
                this.host.emit("step", "ضبط الصوت على " + max2 + "%");
                String volume = this.device.setVolume(optString, max2);
                return volume == null ? info("Volume (" + optString + ") set to " + max2 + "%.") : fail(volume, false);
            }
            return gate;
        }
        if ("flashlight".equals(str)) {
            boolean optBoolean = jSONObject.optBoolean("on", true);
            Result gate2 = gate(optBoolean ? "تشغيل الكشّاف" : "إطفاء الكشّاف");
            if (gate2 == null) {
                this.host.emit("step", optBoolean ? "تشغيل الكشّاف" : "إطفاء الكشّاف");
                String flashlight = this.device.flashlight(optBoolean);
                if (flashlight == null) {
                    return info("Flashlight is now " + (optBoolean ? "on" : "off") + ".");
                }
                return fail(flashlight, false);
            }
            return gate2;
        }
        if ("set_alarm".equals(str)) {
            return setAlarm(jSONObject);
        }
        if ("set_timer".equals(str)) {
            return setTimer(jSONObject);
        }
        if ("open_settings".equals(str)) {
            return openSettings(jSONObject);
        }
        if ("ask_user".equals(str)) {
            String trim = jSONObject.optString("question", "").trim();
            if (trim.length() == 0) {
                trim = "؟";
            }
            String ask = this.host.ask(trim, "ask");
            if (ask == null) {
                throw new InterruptedException();
            }
            return ask.trim().length() == 0 ? ok("The user closed the question without answering.") : ok("The user answered: " + ask.trim());
        }
        if ("done".equals(str)) {
            Result info = info("ok");
            info.done = true;
            info.message = jSONObject.optString("message", "").trim();
            if (info.message.length() == 0) {
                info.message = "تم.";
            }
            info.stay = jSONObject.optBoolean("stay_on_screen", false);
            return info;
        }
        return fail("Unknown tool: " + str, false);
    }

    private Result setAlarm(JSONObject jSONObject) throws InterruptedException {
        int h = jSONObject.optInt("hour", -1);
        int m = jSONObject.optInt("minute", 0);
        if (h < 0 || h > 23 || m < 0 || m > 59) {
            return fail("hour must be 0-23 and minute 0-59.", false);
        }
        String hm = String.format(Locale.US, "%02d:%02d", Integer.valueOf(h), Integer.valueOf(m));
        Result gate = gate("ضبط منبه الساعة " + hm);
        if (gate != null) {
            return gate;
        }
        this.host.emit("step", "ضبط منبه الساعة " + hm);
        String err = this.device.setAlarm(h, m, jSONObject.optString("label", "").trim());
        if (err != null) {
            return fail(err, true);
        }
        this.touched = true;
        // acted stays false: the clock app may set it silently, so an unchanged screen means nothing here
        return ok("Asked the clock app to set an alarm for " + hm + ". If the clock app is showing, confirm or save there; otherwise open the Clock app to verify.");
    }

    private Result setTimer(JSONObject jSONObject) throws InterruptedException {
        int sec = jSONObject.optInt("seconds", 0);
        if (sec < 1 || sec > 86400) {
            return fail("seconds must be 1-86400.", false);
        }
        String what = "ضبط مؤقت لمدة " + (sec / 60) + " د " + (sec % 60) + " ث";
        Result gate = gate(what);
        if (gate != null) {
            return gate;
        }
        this.host.emit("step", what);
        String err = this.device.setTimer(sec, jSONObject.optString("label", "").trim());
        if (err != null) {
            return fail(err, true);
        }
        this.touched = true;
        return ok("Asked the clock app to start a " + sec + "-second timer. If the clock app is showing, confirm or start it there; otherwise open the Clock app to verify.");
    }

    private Result openSettings(JSONObject jSONObject) throws InterruptedException {
        String page = jSONObject.optString("page", "").trim().toLowerCase(Locale.US);
        boolean known = false;
        for (String p : Prompts.SETTINGS_PAGES) {
            if (p.equals(page)) {
                known = true;
            }
        }
        if (!known) {
            return fail("Unknown settings page. Options: " + join(Prompts.SETTINGS_PAGES), false);
        }
        if (blocked("com.android.settings")) {
            return fail("The Settings app is blocked by the user.", false);
        }
        Result gate = gate("فتح صفحة الإعدادات (" + page + ")");
        if (gate != null) {
            return gate;
        }
        this.host.emit("step", "فتح الإعدادات");
        String err = this.device.openSettings(page);
        if (err != null) {
            return fail(err, true);
        }
        this.touched = true;
        Result ok = ok("Opened the " + page + " settings page. Check the screen.");
        ok.acted = true;
        return ok;
    }

    private static String trimNumber(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.format(Locale.US, "%.1f", Double.valueOf(d));
    }

    private static String ridWords(String rid) {
        return rid == null ? "" : rid.replaceAll("([a-z])([A-Z])", "$1 $2").replace('_', ' ').replace('-', ' ');
    }

    private static int riskOf(UiNode n) {
        if (n == null) {
            return 0;
        }
        return Math.max(Math.max(Guard.classify(n.label), Guard.classify(n.desc)), Math.max(Guard.classify(ridWords(n.rid)), Guard.classify(n.actLabel)));
    }

    /* [0] = smallest-area clickable node containing (x,y), [1] = smallest-area node of any kind containing (x,y). */
    private UiNode[] hitAt(int x, int y) {
        UiNode c = null;
        UiNode a = null;
        long ca = Long.MAX_VALUE;
        long aa = Long.MAX_VALUE;
        for (UiNode n : this.screen.nodes) {
            if (x < n.x1 || x >= n.x2 || y < n.y1 || y >= n.y2) {
                continue;
            }
            long ar = ((long) (n.x2 - n.x1)) * (n.y2 - n.y1);
            if (ar < aa) {
                aa = ar;
                a = n;
            }
            if (n.clickable && ar < ca) {
                ca = ar;
                c = n;
            }
        }
        return new UiNode[]{c, a};
    }

    private String appName() {
        return this.screen.appLabel.length() > 0 ? this.screen.appLabel : this.screen.pkg;
    }

    private boolean underKeyboard(UiNode n) {
        return n != null && this.screen.keyboardTop > 0 && n.cy() >= this.screen.keyboardTop;
    }

    private static boolean sameNode(UiNode n, UiNode want) {
        return n.label.equals(want.label) && n.cls.equals(want.cls) && Math.abs(n.x1 - want.x1) <= 8 && Math.abs(n.y1 - want.y1) <= 8 && Math.abs(n.x2 - want.x2) <= 8 && Math.abs(n.y2 - want.y2) <= 8;
    }

    private Result tap(JSONObject jSONObject) throws InterruptedException {
        String str;
        int i;
        int i2;
        String str3;
        boolean z;
        Result blockedHere = blockedHere();
        if (blockedHere == null) {
            blockedHere = ownHere();
        }
        if (blockedHere != null) {
            return blockedHere;
        }
        boolean optBoolean = jSONObject.optBoolean("long_press", false);
        UiNode element = element(jSONObject);
        UiNode hitNode = null;
        String target = "";
        int risk;
        if (has(jSONObject, "element_id")) {
            if (element == null) {
                return fail("There is no element with id " + jSONObject.opt("element_id") + " on the current screen. Use an id from the latest screen list.", true);
            }
            i2 = element.cx();
            i = element.cy();
            if (element.label.length() > 0) {
                str = element.label;
            } else {
                str = element.rid.length() > 0 ? element.rid : element.cls;
            }
            risk = riskOf(element);
            if (element.label.length() == 0) {
                UiNode[] hh = hitAt(element.cx(), element.cy());
                if (hh[0] != null && hh[0] != element) {
                    risk = Math.max(risk, riskOf(hh[0]));
                }
            }
        } else if (has(jSONObject, "x") && has(jSONObject, "y")) {
            int[] real = toReal(jSONObject.optDouble("x"), jSONObject.optDouble("y"));
            i2 = real[0];
            i = real[1];
            UiNode[] hh = hitAt(i2, i);
            risk = Math.max(riskOf(hh[0]), hh[1] == null ? 0 : Guard.classify(hh[1].label));
            target = jSONObject.optString("target", "").trim();
            risk = Math.max(risk, Guard.classify(target));
            String where = "(" + jSONObject.optInt("x") + "," + jSONObject.optInt("y") + ")";
            String name = hh[0] != null && hh[0].label.length() > 0 ? hh[0].label : hh[1] != null && hh[1].label.length() > 0 ? hh[1].label : target;
            str = name.length() > 0 ? name + " " + where : where;
            hitNode = hh[0] != null ? hh[0] : hh[1];
        } else {
            return fail("tap needs element_id, or both x and y.", false);
        }
        String ctx = "";
        // x,y taps with nothing labelled under the point (WebView/Flutter) fall back to the model's own target text
        String g = Guard.normalize(element != null ? (element.label.length() > 0 ? element.label : element.desc) : (hitNode != null && hitNode.label.length() > 0 ? hitNode.label : target));
        if (GENERIC_OK.contains(g)) {
            for (UiNode n : this.screen.nodes) {
                if (!n.clickable && !n.editable) {
                    int c = Guard.classify(n.label);
                    if (c > 0 && ctx.length() == 0) {
                        ctx = n.label;
                    }
                    risk = Math.max(risk, c);
                }
            }
        }
        if (this.replyMode && risk > 0) {
            // Nobody is there to confirm: payment and delete controls are refused even when the owner chose money-only confirmation.
            this.refusedForOwner = true;
            return fail("Refused in auto-reply mode: this needs the owner.", false);
        }
        boolean equals = "every".equals(this.cfg.confirmMode);
        boolean z2 = risk == 2 || (risk == 1 && !"money".equals(this.cfg.confirmMode));
        if (equals || z2) {
            UiNode want = element != null ? element : hitNode;
            String str5 = appName();
            String str2 = "سيضغط المساعد على «" + shorten(str, 60) + "»" + (str5.length() > 0 ? " في " + str5 : "") + ".";
            if (risk == 2) {
                str2 = str2 + "\nهذا الزر قد يدفع مالاً أو يُتمّ عملية شراء.";
            } else if (risk == 1) {
                str2 = str2 + "\nهذا الزر قد يحذف شيئاً نهائياً.";
            }
            if (ctx.length() > 0) {
                str2 = str2 + "\nالسياق على الشاشة: «" + shorten(ctx, 60) + "»";
            }
            if (!confirm(str2 + "\nهل توافق؟")) {
                return fail("The user declined this tap in the app's confirmation dialog. Do not retry it; ask what they want instead, or call done.", false);
            }
            // The confirmation paused the app; lists that reload on resume may have moved. Look again before tapping.
            String moved = "The screen changed while waiting for approval; look at it again and decide.";
            if (this.device.ownFront()) {
                return fail(moved, true);
            }
            this.device.settle(300L, this.cfg.waitIdle);
            checkStop();
            Screen s = this.device.readScreen(this.cfg.includeKeyboard);
            if (s == null || s.own) {
                return fail(moved, true);
            }
            this.screen = s;
            updateScale(s);
            if (want != null) {
                UiNode found = null;
                for (UiNode n : s.nodes) {
                    if (sameNode(n, want)) {
                        found = n;
                        break;
                    }
                }
                if (found == null) {
                    return fail("The screen changed while waiting for approval (the item moved or disappeared). Look again; the user must approve again.", true);
                }
                if (element != null) {
                    element = found;
                    i2 = found.cx();
                    i = found.cy();
                }
            }
        }
        // Element taps must not land on the on-screen keyboard (x,y taps there may intend a key; leave them).
        boolean underKb = underKeyboard(element);
        if (underKb && element.y1 < this.screen.keyboardTop - 8) {
            i = (element.y1 + this.screen.keyboardTop) / 2;
            underKb = false;
        }
        this.host.emit("step", (optBoolean ? "ضغط مطوّل على «" : "ضغط على «") + shorten(str, 40) + "»");
        String optString = jSONObject.optString("method", "");
        if (optBoolean) {
            z = false;
            str3 = "touch";
            boolean triedLong = false;
            if (element != null && (underKb || this.device.touchWorks() == 0 || "click".equals(optString))) {
                z = this.device.longClick(element);
                str3 = "long-click";
                triedLong = true;
            }
            if (!z && (!underKb || this.cfg.includeKeyboard)) {
                checkStop();
                z = this.device.tap(i2, i, 750L);
                str3 = "touch";
                if (!z && element != null && !triedLong) {
                    checkStop();
                    z = this.device.longClick(element);
                    str3 = "long-click";
                }
            }
        } else if (underKb) {
            z = this.device.click(element);
            str3 = "click";
            if (!z && this.cfg.includeKeyboard) {
                // with "read keyboard keys" on, the element may be a key itself: touch it
                checkStop();
                z = this.device.tap(i2, i, 60L);
                str3 = "touch";
            }
        } else if (!"touch".equals(optString) && ("click".equals(optString) || this.device.touchWorks() == 0 || ("click".equals(this.cfg.tapMode) && element != null && element.clickable))) {
            z = element != null ? this.device.click(element) : this.device.clickAt(i2, i);
            str3 = "click";
            if (!z) {
                checkStop();
                str3 = "touch";
                z = this.device.tap(i2, i, 60L);
            }
        } else {
            z = this.device.tap(i2, i, 60L);
            str3 = "touch";
            if (!z) {
                checkStop();
                str3 = "click";
                z = element != null ? this.device.click(element) : this.device.clickAt(i2, i);
            }
        }
        this.touched = true;
        this.host.trace("tap by " + str3 + (z ? "" : " failed") + " at " + i2 + "," + i);
        if (!z) {
            if (underKb) {
                return fail("That element is under the on-screen keyboard. Close the keyboard with press_key back, then tap it again.", true);
            }
            return fail("The tap could not be performed. Try again, or use another way.", true);
        }
        Result ok = ok("Tapped " + str + ".");
        ok.acted = true;
        return ok;
    }

    private UiNode focusedField() {
        for (UiNode n : this.screen.nodes) {
            if (n.editable && n.flags.contains("focused")) {
                return n;
            }
        }
        return null;
    }

    private boolean focusedPassword() {
        for (UiNode n : this.screen.nodes) {
            if (n.flags.contains("focused") && n.flags.contains("password")) {
                return true;
            }
        }
        return false;
    }

    /* Enter in a form next to a payment button may submit it: ask first. Returns null when it may go ahead. */
    private Result enterCheck(UiNode field) throws InterruptedException {
        if (field != null) {
            String f = Guard.normalize(ridWords(field.rid) + " " + field.label + " " + field.text);
            if (f.contains("search") || f.contains("بحث")) {
                return null;
            }
        }
        String why = null;
        for (UiNode n : this.screen.nodes) {
            if (n.clickable && !n.editable) {
                if (Guard.classify(n.label) == Guard.MONEY) {
                    why = n.label;
                    break;
                }
                if (Guard.classify(n.desc) == Guard.MONEY) {
                    why = n.desc;
                    break;
                }
            }
        }
        if (why == null) {
            return null;
        }
        if (!confirm("سيضغط المساعد مفتاح الإدخال في " + appName() + "، وقد يُرسل ذلك النموذج أو يُتمّ دفعاً («" + shorten(why, 40) + "»).\nهل توافق؟")) {
            return fail("The user declined pressing enter on this screen. Nothing was typed or sent. Do not retry it; ask what they want instead, or call done.", false);
        }
        return null;
    }

    private Result typeText(JSONObject jSONObject) throws InterruptedException {
        Result blockedHere = blockedHere();
        if (blockedHere == null) {
            blockedHere = ownHere();
        }
        if (blockedHere != null) {
            return blockedHere;
        }
        String optString = jSONObject.optString("text", "");
        UiNode element = element(jSONObject);
        if (has(jSONObject, "element_id") && element == null) {
            return fail("There is no element with id " + jSONObject.opt("element_id") + " on the current screen.", true);
        }
        boolean enter = jSONObject.optBoolean("press_enter", false);
        boolean every = "every".equals(this.cfg.confirmMode);
        // a non-editable target (a label next to the field) leaves the text in the focused field: check that one too
        boolean pw = (element != null && element.flags.contains("password")) || ((element == null || !element.editable) && focusedPassword());
        int digits = 0;
        for (int k = 0; k < optString.length(); k++) {
            if (Character.isDigit(optString.charAt(k))) {
                digits++;
            }
        }
        String shownStep = pw ? "كتابة كلمة مرور" : digits >= 4 ? "كتابة نص (" + optString.length() + " حرفاً)" : "كتابة «" + shorten(optString, 50) + "»";
        if (pw) {
            String app = appName();
            String where = this.screen.appLabel.length() > 0 && this.screen.pkg.length() > 0 ? app + " (" + this.screen.pkg + ")" : app;
            if (!confirm("سيكتب المساعد كلمة مرور أو رمزاً سرياً في «" + where + "»" + (enter && every ? " ثم يضغط مفتاح الإدخال" : "") + ".\nهل توافق؟")) {
                return fail("The user declined typing into this password field. Do not retry; ask the user or call done.", false);
            }
        } else {
            Result gate = gate("كتابة «" + shorten(optString, 60) + "»" + (enter ? " ثم ضغط مفتاح الإدخال" : ""));
            if (gate != null) {
                return gate;
            }
        }
        if (enter && !every) {
            Result check = enterCheck(element != null && element.editable ? element : focusedField());
            if (check != null) {
                return check;
            }
        }
        this.host.emit("step", shownStep);
        if (element != null) {
            boolean ukb = underKeyboard(element);
            if (this.device.touchWorks() == 0 || (ukb && element.y1 >= this.screen.keyboardTop - 8)) {
                this.device.click(element);
            } else {
                this.device.tap(element.cx(), ukb ? (element.y1 + this.screen.keyboardTop) / 2 : element.cy(), 60L);
            }
            if (element.editable) {
                this.device.settle(350L, false);
            } else {
                // e.g. a search icon: the new search screen may take a while to focus its field
                this.device.settle(this.cfg.settleMs, this.cfg.waitIdle);
            }
        }
        this.touched = true;
        Device device = this.device;
        if (element == null || !element.editable) {
            element = null;
        }
        String text = device.setText(element, optString, jSONObject.optBoolean("append", false));
        if (text != null) {
            return fail("Could not type: " + text + " Tap the text field first, then call type_text without element_id.", true);
        }
        String str = "Typed the text.";
        if (enter) {
            this.device.settle(200L, false);
            int r = this.device.imeEnterResult();
            if (r == 2) {
                str = str + " The field is a multi-line message box; enter would only add a new line, so nothing was sent. Tap the app's Send button now.";
            } else if (r == 0) {
                str = str + " (The enter key is not available here; tap the search or send button instead.)";
            }
        }
        Result ok = ok(str);
        ok.acted = true;
        return ok;
    }

    private Result scroll(JSONObject jSONObject) throws InterruptedException {
        double d;
        String str;
        int[] iArr;
        String str2;
        Result blockedHere = blockedHere();
        if (blockedHere == null) {
            blockedHere = ownHere();
        }
        if (blockedHere == null) {
            String optString = jSONObject.optString("direction", "down");
            UiNode element = element(jSONObject);
            if (has(jSONObject, "element_id") && element == null) {
                return fail("There is no element with id " + jSONObject.opt("element_id") + " on the current screen.", true);
            }
            int i = 0;
            int i2 = 0;
            int i3 = this.screen.w;
            int i4 = this.screen.h;
            UiNode target = null;
            if (element != null && element.scrollable) {
                target = element;
            } else if (element != null) {
                // a row inside a list: scroll the smallest scrollable container around it
                long best = Long.MAX_VALUE;
                int ex = element.cx();
                int ey = element.cy();
                for (UiNode n : this.screen.nodes) {
                    if (n.scrollable && ex >= n.x1 && ex < n.x2 && ey >= n.y1 && ey < n.y2) {
                        long ar = ((long) (n.x2 - n.x1)) * (n.y2 - n.y1);
                        if (ar < best) {
                            best = ar;
                            target = n;
                        }
                    }
                }
            }
            if (target != null) {
                i = target.x1;
                i2 = target.y1;
                i3 = target.x2;
                i4 = target.y2;
            } else if (this.screen.keyboardTop > 0 && this.screen.keyboardTop > i2) {
                // keep the default swipe off the on-screen keyboard
                i4 = this.screen.keyboardTop;
            }
            int i5 = (i + i3) / 2;
            int i6 = (i2 + i4) / 2;
            int i7 = i3 - i;
            int i8 = i4 - i2;
            String optString2 = jSONObject.optString("distance", "normal");
            if ("short".equals(optString2)) {
                d = 0.22d;
            } else {
                d = "long".equals(optString2) ? 0.65d : 0.42d;
            }
            int i9 = (int) ((i7 * d) / 2.0d);
            int i10 = (int) ((d * i8) / 2.0d);
            if ("down".equals(optString)) {
                int[] iArr2 = {i5, i6 + i10, i5, i6 - i10};
                str = "للأسفل";
                iArr = iArr2;
            } else if ("up".equals(optString)) {
                int[] iArr3 = {i5, i6 - i10, i5, i10 + i6};
                str = "للأعلى";
                iArr = iArr3;
            } else if ("right".equals(optString)) {
                str = "لليمين";
                iArr = new int[]{i5 + i9, i6, i5 - i9, i6};
            } else {
                if (!"left".equals(optString)) {
                    return fail("direction must be down, up, left or right.", false);
                }
                str = "لليسار";
                iArr = new int[]{i5 - i9, i6, i5 + i9, i6};
            }
            Result gate = gate("تمرير " + str);
            if (gate != null) {
                return gate;
            }
            this.host.emit("step", "تمرير " + str);
            this.touched = true;
            UiNode biggestScrollable = target != null ? target : biggestScrollable();
            boolean z = "down".equals(optString) || "right".equals(optString);
            boolean z2 = false;
            String str3 = "gesture";
            if (this.device.touchWorks() == 0 && biggestScrollable != null) {
                str3 = "list";
                z2 = this.device.scrollNode(biggestScrollable, z);
            }
            if (!z2) {
                if (str3.equals("list")) {
                    checkStop();
                }
                z2 = this.device.swipe(iArr[0], iArr[1], iArr[2], iArr[KEEP_MIN], 350L);
                str3 = "gesture";
            }
            if (z2 || biggestScrollable == null || this.device.touchWorks() == 0) {
                str2 = str3;
            } else {
                checkStop();
                z2 = this.device.scrollNode(biggestScrollable, z);
                str2 = "list";
            }
            this.host.trace("scroll by " + str2 + (z2 ? "" : " failed"));
            if (!z2) {
                return fail("The scroll gesture could not be performed.", true);
            }
            Result ok = ok("Scrolled " + optString + ".");
            ok.acted = true;
            return ok;
        }
        return blockedHere;
    }

    private UiNode biggestScrollable() {
        UiNode uiNode = null;
        long j = 0;
        for (UiNode uiNode2 : this.screen.nodes) {
            if (uiNode2.scrollable) {
                long j2 = (uiNode2.x2 - uiNode2.x1) * (uiNode2.y2 - uiNode2.y1);
                if (j2 <= j) {
                    j2 = j;
                    uiNode2 = uiNode;
                }
                j = j2;
                uiNode = uiNode2;
            }
        }
        return uiNode;
    }

    private Result swipe(JSONObject jSONObject) throws InterruptedException {
        Result blockedHere = blockedHere();
        if (blockedHere == null) {
            blockedHere = ownHere();
        }
        if (blockedHere == null) {
            if (!has(jSONObject, "x1") || !has(jSONObject, "y1") || !has(jSONObject, "x2") || !has(jSONObject, "y2")) {
                return fail("swipe needs x1, y1, x2, y2.", false);
            }
            int[] real = toReal(jSONObject.optDouble("x1"), jSONObject.optDouble("y1"));
            int[] real2 = toReal(jSONObject.optDouble("x2"), jSONObject.optDouble("y2"));
            long max = Math.max(50L, Math.min(3000L, jSONObject.optLong("duration_ms", 300L)));
            // "Slide to pay" / "swipe to delete" controls: check the control under the start point
            UiNode[] hh = hitAt(real[0], real[1]);
            UiNode n = hh[0] != null ? hh[0] : hh[1];
            int risk = n == null ? 0 : riskOf(n);
            if (this.replyMode && risk > 0) {
                this.refusedForOwner = true;
                return fail("Refused in auto-reply mode: this needs the owner.", false);
            }
            boolean need = risk == Guard.MONEY || (risk == Guard.DESTRUCTIVE && !"money".equals(this.cfg.confirmMode));
            Result gate = null;
            if (need) {
                String app = appName();
                if (!confirm("سيسحب المساعد على «" + shorten(n.label.length() > 0 ? n.label : n.desc.length() > 0 ? n.desc : n.actLabel.length() > 0 ? n.actLabel : n.rid, 60) + "»" + (app.length() > 0 ? " في " + app : "") + ".\n" + (risk == Guard.MONEY ? "قد يدفع هذا مالاً أو يُتمّ عملية شراء." : "قد يحذف هذا شيئاً نهائياً.") + "\nهل توافق؟")) {
                    return fail("The user declined this swipe. Do not retry it; ask what they want instead, or call done.", false);
                }
            } else {
                gate = gate("سحب على الشاشة");
            }
            if (gate == null) {
                this.host.emit("step", "سحب على الشاشة");
                this.touched = true;
                if (!this.device.swipe(real[0], real[1], real2[0], real2[1], max)) {
                    return fail("The swipe could not be performed.", true);
                }
                Result ok = ok("Swiped.");
                ok.acted = true;
                return ok;
            }
            return gate;
        }
        return blockedHere;
    }

    private Result pressKey(JSONObject jSONObject) throws InterruptedException {
        String lowerCase = jSONObject.optString("key", "").toLowerCase(Locale.US);
        boolean z = false;
        for (String str : Prompts.KEYS) {
            if (str.equals(lowerCase)) {
                z = true;
            }
        }
        if (!z) {
            return fail("Unknown key. Options: " + join(Prompts.KEYS), false);
        }
        String keyName = keyName(lowerCase);
        Result gate = gate(keyName);
        if (gate == null && "enter".equals(lowerCase) && !"every".equals(this.cfg.confirmMode)) {
            gate = enterCheck(focusedField());
        }
        if (gate == null) {
            this.host.emit("step", keyName);
            this.touched = true;
            if ("enter".equals(lowerCase)) {
                int r = this.device.imeEnterResult();
                if (r == 2) {
                    return fail("This is a multi-line message box: enter does not send here. Tap the Send button.", true);
                }
                return r == 0 ? fail("The enter key is not available here; tap the search or send button instead.", true) : ok("Pressed enter.");
            }
            String key = this.device.key(lowerCase);
            return key != null ? fail(key, true) : ok("Pressed " + lowerCase + ".");
        }
        return gate;
    }

    private static String keyName(String str) {
        return "back".equals(str) ? "رجوع" : "home".equals(str) ? "الذهاب إلى الشاشة الرئيسية" : "recents".equals(str) ? "فتح التطبيقات الأخيرة" : "notifications".equals(str) ? "فتح لوحة الإشعارات" : "quick_settings".equals(str) ? "فتح الإعدادات السريعة" : "close_panels".equals(str) ? "إغلاق اللوحات" : "power_menu".equals(str) ? "فتح قائمة الطاقة" : "lock_screen".equals(str) ? "قفل الشاشة" : "enter".equals(str) ? "ضغط مفتاح الإدخال" : "volume_up".equals(str) ? "رفع الصوت" : "volume_down".equals(str) ? "خفض الصوت" : "mute".equals(str) ? "كتم الصوت" : "unmute".equals(str) ? "إلغاء كتم الصوت" : "play_pause".equals(str) ? "تشغيل أو إيقاف الوسائط" : "media_next".equals(str) ? "المقطع التالي" : "media_previous".equals(str) ? "المقطع السابق" : str;
    }

    private static String join(String[] strArr) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < strArr.length) {
            sb.append(i > 0 ? ", " : "").append(strArr[i]);
            i++;
        }
        return sb.toString();
    }

    private Result openApp(JSONObject jSONObject) throws InterruptedException {
        String trim = jSONObject.optString("app", jSONObject.optString("package", "")).trim();
        if (trim.length() == 0) {
            return fail("app is empty.", false);
        }
        String[] resolveApp = this.device.resolveApp(trim);
        if (resolveApp == null) {
            String closest = closestApps(trim);
            if (closest.length() > 0) {
                return fail("No installed app matches \"" + trim + "\". Closest: " + closest + ". Use open_app with one of these, or call list_apps.", false);
            }
            return fail("No installed app matches \"" + trim + "\". Call list_apps to see the names.", false);
        }
        if (blocked(resolveApp[0])) {
            return fail(resolveApp[1] + " (" + resolveApp[0] + ") is blocked by the user. Do not open it; tell the user if the task needs it.", false);
        }
        Result gate = gate("فتح تطبيق " + resolveApp[1]);
        if (gate == null) {
            this.host.emit("step", "فتح " + resolveApp[1]);
            String foreground = foreground();
            String launch = this.device.launch(resolveApp[0]);
            if (launch != null) {
                return fail(launch, false);
            }
            this.touched = true;
            String waitFront = waitFront(resolveApp[0], this.launchBlocked ? 2500L : 3500L);
            this.host.trace("open_app " + resolveApp[0] + ": front was " + (foreground.length() > 0 ? foreground : "?") + ", now " + (waitFront.length() > 0 ? waitFront : "?"));
            if (waitFront.equals(resolveApp[0])) {
                return ok("Opened " + resolveApp[1] + " (" + resolveApp[0] + ").");
            }
            if (foreground.length() == 0 || waitFront.length() == 0 || !waitFront.equals(foreground)) {
                return ok("Launched " + resolveApp[1] + " (" + resolveApp[0] + "). Check the screen below to see what is in front.");
            }
            if (!this.launchBlocked) {
                this.launchBlocked = true;
                this.host.emit("info", "هاتفك منع فتح التطبيق مباشرة، فسيفتحه المساعد من الشاشة الرئيسية. لتسريع ذلك افتح الإعدادات ← الصلاحيات ← «فتح التطبيقات مباشرة».");
            }
            this.device.key("home");
            this.device.settle(500L, false);
            return fail("The phone refused to open " + resolveApp[1] + " directly (it restricts apps from opening other apps). The home screen is showing now. Find the \"" + resolveApp[1] + "\" icon and tap it. If it is not on this page, swipe between the home pages, open the app drawer (swipe up from the middle of the screen), or use the launcher's search. Do not call open_app for it again.", true);
        }
        return gate;
    }

    /* Up to 10 installed apps sharing any 3-character piece with the query, as "label (pkg)". */
    private String closestApps(String query) {
        String q = Guard.normalize(query);
        if (q.length() < 3) {
            return "";
        }
        List<String> grams = new ArrayList<String>();
        for (int k = 0; k + 3 <= q.length(); k++) {
            String gram = q.substring(k, k + 3);
            if (gram.indexOf(' ') < 0 && !grams.contains(gram)) {
                grams.add(gram);
            }
        }
        if (grams.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        int found = 0;
        List<String[]> apps;
        try {
            apps = this.device.listApps();
        } catch (RuntimeException e) {
            return "";
        }
        if (apps == null) {
            return "";
        }
        for (String[] app : apps) {
            if (found >= 10) {
                break;
            }
            if (app == null || app.length < 2 || app[0] == null || app[1] == null) {
                continue;
            }
            String label = Guard.normalize(app[0]);
            String pkg = app[1].toLowerCase(Locale.US);
            for (String gram : grams) {
                if (label.contains(gram) || pkg.contains(gram)) {
                    sb.append(found > 0 ? ", " : "").append(app[0]).append(" (").append(app[1]).append(")");
                    found++;
                    break;
                }
            }
        }
        return sb.toString();
    }

    private String waitFront(String str, long j) throws InterruptedException {
        String foreground;
        long currentTimeMillis = System.currentTimeMillis() + j;
        do {
            this.device.settle(150L, false);
            checkStop();
            foreground = foreground();
            if (foreground.equals(str)) {
                break;
            }
        } while (System.currentTimeMillis() < currentTimeMillis);
        return foreground;
    }

    private Result listApps(JSONObject jSONObject) {
        String normalize = Guard.normalize(jSONObject.optString("filter", ""));
        this.host.emit("step", normalize.length() > 0 ? "البحث في التطبيقات عن «" + shorten(jSONObject.optString("filter"), 30) + "»" : "عرض التطبيقات المثبّتة");
        List<String[]> listApps = this.device.listApps();
        StringBuilder sb = new StringBuilder();
        int i = 0;
        int i2 = 0;
        for (String[] strArr : listApps) {
            if (normalize.length() <= 0 || Guard.normalize(strArr[0]).contains(normalize) || strArr[1].toLowerCase(Locale.US).contains(normalize)) {
                if (i2 >= 120) {
                    i++;
                } else {
                    sb.append(i2 > 0 ? "\n" : "").append(strArr[0]).append(" (").append(strArr[1]).append(")");
                    if (blocked(strArr[1])) {
                        sb.append(" [blocked by user]");
                    }
                    i2++;
                }
            }
        }
        if (i > 0) {
            sb.append("\n... (").append(i).append(" more)");
        }
        return info(i2 == 0 ? "No matching apps." : sb.toString());
    }

    private Result openUrl(JSONObject jSONObject) throws InterruptedException {
        String trim = jSONObject.optString("url", "").trim();
        if (trim.length() == 0) {
            return fail("url is empty.", false);
        }
        int indexOf = trim.indexOf(58);
        String lowerCase = indexOf > 0 ? trim.substring(0, indexOf).toLowerCase(Locale.US) : "";
        if (!lowerCase.matches("[a-z][a-z0-9+.\\-]*")) {
            trim = "https://" + trim;
            lowerCase = "https";
        }
        if (!" http https tel sms smsto mailto geo market ".contains(" " + lowerCase + " ")) {
            return fail("Links of type " + lowerCase + ": cannot be opened. Allowed: http(s), tel, sms, mailto, geo, market.", false);
        }
        boolean confirmedTel = false;
        if ("tel".equals(lowerCase)) {
            // USSD / MMI codes (*...#) can move balance or change call forwarding
            String num = trim.substring(trim.indexOf(':') + 1).replaceAll("(?i)%2a", "*").replaceAll("(?i)%23", "#");
            if (num.indexOf('*') >= 0 || num.indexOf('#') >= 0) {
                if (!confirm("سيفتح المساعد رمز خدمة في تطبيق الهاتف: «" + shorten(num, 40) + "».\nقد يحوّل رصيداً أو يغيّر إعدادات المكالمات.\nهل توافق؟")) {
                    return fail("The user declined this service code. Do not retry it.", false);
                }
                confirmedTel = true;
            }
        }
        Result gate = confirmedTel ? null : gate("فتح " + shorten(trim, 60));
        if (gate != null) {
            return gate;
        }
        this.host.emit("step", "فتح " + shorten(trim, 70));
        String foreground = foreground();
        String openUrl = this.device.openUrl(trim);
        if (openUrl != null) {
            return fail(openUrl, false);
        }
        this.touched = true;
        this.device.settle(900L, false);
        String foreground2 = foreground();
        this.host.trace("open_url (" + lowerCase + "): front was " + (foreground.length() > 0 ? foreground : "?") + ", now " + (foreground2.length() > 0 ? foreground2 : "?"));
        String str = "Opened " + trim + ".";
        if (foreground.length() > 0 && foreground2.equals(foreground)) {
            str = str + " (The app in front did not change. If the screen below does not show the link, the phone blocked it: open the browser or the right app from the home screen and go there by hand.)";
        }
        return ok(str);
    }

    private JSONObject toolResult(JSONObject jSONObject, Result result, String str) throws InterruptedException {
        JSONArray jSONArray = new JSONArray();
        JSONObject textBlock = textBlock(result.text);
        jSONArray.put(textBlock);
        if (result.observe) {
            this.device.settle(this.cfg.settleMs, this.cfg.waitIdle);
            Obs obs = new Obs();
            obs.container = jSONArray;
            observe(jSONArray, obs, result.image);
            this.obs.add(obs);
            if (result.acted && !result.error && !this.screen.own && str.equals(signature(this.screen))) {
                result.text += " Nothing on the screen changed after this action.";
                try {
                    textBlock.put("text", result.text);
                } catch (JSONException e) {
                }
            }
        }
        try {
            JSONObject put = new JSONObject().put("type", "tool_result").put("tool_use_id", jSONObject.optString("id")).put("content", jSONArray);
            if (result.error) {
                put.put("is_error", true);
            }
            return put;
        } catch (JSONException e2) {
            throw new IllegalStateException(e2);
        }
    }

    private static JSONObject bareResult(JSONObject jSONObject, String str) {
        try {
            return new JSONObject().put("type", "tool_result").put("tool_use_id", jSONObject.optString("id")).put("content", new JSONArray().put(textBlock(str))).put("is_error", true);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    public synchronized Outcome run(String str, String str2, Config config) {
        Outcome outcome;
        this.cfg = config;
        this.replyMode = REPLY_MODE.equals(str2);
        this.refusedForOwner = false;
        this.touched = false;
        this.poisoned = false;
        this.lastApp = "";
        this.toldReturn = false;
        this.waitStreak = 0;
        this.steps = 0;
        this.tokensOut = 0;
        this.tokensIn = 0;
        this.client.reset();
        Kept kept = null;
        if (this.replyMode) {
            kept = new Kept(new ArrayList<JSONObject>(this.messages), new ArrayList<Obs>(this.obs), new ArrayList<JSONObject>(this.tasks), this.lastSystem);
            this.messages.clear();
            this.obs.clear();
            this.tasks.clear();
            this.lastSystem = null;
        }
        outcome = new Outcome();
        String str3 = "[task ended]";
        try {
            if (this.cfg.apiKey.length() == 0) {
                throw new Problem("لم يُضبط مفتاح API بعد. أدخله من الإعدادات.");
            }
            if (!this.cfg.remember) {
                reset();
            }
            JSONArray jSONArray = new JSONArray();
            jSONArray.put(textBlock(str));
            if ("chat".equals(str2)) {
                Screen readScreen = this.device.readScreen(false);
                Screen screen = new Screen();
                screen.w = readScreen.w;
                screen.h = readScreen.h;
                screen.own = true;
                this.screen = screen;
                updateScale(screen);
                jSONArray.put(textBlock("[The phone is showing Phone Agent's own chat screen right now. Do not interact with it; go straight to what the task needs. Coordinate space: " + vw() + "x" + vh() + ".]"));
            } else {
                Obs obs = new Obs();
                obs.container = jSONArray;
                observe(jSONArray, obs, false);
                this.obs.add(obs);
            }
            JSONObject message = message("user", jSONArray);
            this.messages.add(message);
            this.tasks.add(message);
            trim();
            this.host.trace("task from " + str2 + ": model " + this.cfg.model + ", effort " + this.cfg.effort + ", max_tokens " + this.cfg.maxTokens + ", screen " + this.screen.w + "x" + this.screen.h + ", history " + this.messages.size());
            loop(outcome);
        } catch (InterruptedException e) {
            Thread.interrupted();
            this.host.emit("info", "تم الإيقاف.");
            outcome.status = "stopped";
            outcome.message = "تم الإيقاف.";
            str3 = "[task stopped by the user]";
        } catch (Problem e2) {
            this.host.trace("problem: " + e2.getMessage());
            this.host.emit("error", e2.getMessage());
            outcome.message = e2.getMessage();
            str3 = "[task ended with an error]";
        } catch (ClaudeClient.ApiException e3) {
            String message2 = e3.getMessage();
            if (this.poisoned) {
                message2 = message2 + "\nبدأ المساعد سياقاً جديداً للمحادثة. أعد إرسال الأمر.";
            }
            this.host.emit("error", message2);
            outcome.message = message2;
            str3 = "[task ended with an error]";
        } catch (RuntimeException e4) {
            this.host.trace("crash: " + stack(e4));
            String str4 = "خطأ غير متوقع: " + e4;
            this.host.emit("error", str4);
            outcome.message = str4;
            str3 = "[task ended with an error]";
        } finally {
            if (this.poisoned) {
                reset();
                this.host.trace("conversation reset after a rejected request");
            } else {
                seal(str3);
            }
            outcome.touched = this.touched;
            outcome.steps = this.steps;
            outcome.tokens = this.tokensIn + this.tokensOut;
            if (kept != null) {
                this.messages.clear();
                this.messages.addAll(kept.messages);
                this.obs.clear();
                this.obs.addAll(kept.obs);
                this.tasks.clear();
                this.tasks.addAll(kept.tasks);
                this.lastSystem = kept.lastSystem;
            }
            if (this.tokensIn + this.tokensOut > 0) {
                this.host.emit("info", "الخطوات: " + this.steps + "، الاستهلاك: " + String.format(Locale.US, "%.1f", Double.valueOf((this.tokensIn + this.tokensOut) / 1000.0d)) + " ألف توكن");
            }
        }
        return outcome;
    }

    private JSONObject call(String str, boolean z) throws InterruptedException, ClaudeClient.ApiException {
        JSONObject send;
        int min;
        int i = this.cfg.maxTokens;
        boolean z2 = false;
        boolean z3 = false;
        boolean stripped = false;
        while (true) {
            checkStop();
            long currentTimeMillis = System.currentTimeMillis();
            try {
                send = this.client.send(this.cfg, str, this.replyMode ? this.replyTools : this.tools, this.messages, i, this.listener);
                int i2 = 0;
                int i3 = 0;
                int i4 = 0;
                JSONObject optJSONObject = send.optJSONObject("usage");
                if (optJSONObject != null) {
                    i3 = optJSONObject.optInt("cache_read_input_tokens");
                    i2 = optJSONObject.optInt("input_tokens") + optJSONObject.optInt("cache_creation_input_tokens") + i3;
                    i4 = optJSONObject.optInt("output_tokens");
                    this.tokensIn += i2;
                    this.tokensOut += i4;
                }
                String optString = send.optString("stop_reason", "");
                this.host.trace("api ok " + (System.currentTimeMillis() - currentTimeMillis) + " ms, stop=" + (optString.length() > 0 ? optString : "?") + ", in " + i2 + " (cached " + i3 + "), out " + i4 + ", max " + i + ", " + this.messages.size() + " messages, " + this.client.mode());
                if ("max_tokens".equals(optString) && (min = Math.min(BUDGET_TOP, Math.max(i * 2, 12000))) > i) {
                    this.host.progress(this.steps, "ردّ طويل، يعيد المحاولة…");
                    i = min;
                } else {
                    if (!"model_context_window_exceeded".equals(optString) || z2) {
                        break;
                    }
                    slim();
                    z2 = true;
                }
            } catch (ClaudeClient.ApiException e) {
                this.host.trace("api FAILED " + e.status + " " + e.type + (e.code.length() > 0 ? "/" + e.code : "") + ": " + shorten(e.detail, 300) + (e.requestId.length() > 0 ? " [" + e.requestId + "]" : ""));
                String d = e.detail.toLowerCase(Locale.US);
                if (e.badRequest() && !stripped && (d.contains("signature") || d.contains("different conversation") || d.contains("thinking"))) {
                    stripThinking();
                    stripped = true;
                    this.host.trace("thinking blocks removed after a rejected request");
                } else if (e.tooLong() && !z2) {
                    slim();
                    z2 = true;
                } else if (e.badRequest() && z && !z3 && this.tasks.size() > 1) {
                    dropOlderTasks();
                    this.host.trace("older tasks dropped after a rejected request");
                    this.host.emit("info", "تعذّرت متابعة المحادثة السابقة، فبدأ المساعد سياقاً جديداً لهذا الأمر.");
                    z3 = true;
                } else {
                    if (e.badRequest() || e.tooLong()) {
                        this.poisoned = true;
                        throw e;
                    }
                    throw e;
                }
            }
        }
        return send;
    }

    private static String refusal(JSONObject jSONObject) {
        String str = "";
        JSONObject optJSONObject = jSONObject.optJSONObject("stop_details");
        if (optJSONObject != null) {
            str = optJSONObject.optString("explanation", "");
            if (str.length() == 0) {
                str = optJSONObject.optString("category", optJSONObject.optString("type", ""));
            }
        }
        return "رفض النموذج متابعة هذا الطلب" + (str.length() > 0 ? " (" + shorten(str, MAX_ELEMENTS) + ")" : "") + ". أعد صياغته، أو جرّب نموذجاً آخر من الإعدادات.";
    }

    /* The screen content that tripped the safety classifier would be resent with every later command; drop the refused task. */
    private void dropRefusedTask(JSONObject call) {
        JSONObject t = this.tasks.isEmpty() ? null : this.tasks.get(this.tasks.size() - 1);
        if (t == null) {
            return;
        }
        int idx = -1;
        for (int k = 0; k < this.messages.size(); k++) {
            if (this.messages.get(k) == t) {
                idx = k;
                break;
            }
        }
        if (idx >= 0) {
            while (this.messages.size() > idx) {
                this.messages.remove(this.messages.size() - 1);
            }
            this.tasks.remove(this.tasks.size() - 1);
            syncObs();
            JSONObject details = call.optJSONObject("stop_details");
            this.host.trace("refused task removed from history" + (details != null ? " (" + details.optString("category") + ")" : ""));
        }
    }

    private void loop(Outcome outcome) throws InterruptedException, ClaudeClient.ApiException {
        String system = this.replyMode ? Prompts.replySystem(this.cfg, vw(), vh()) : Prompts.system(this.cfg, vw(), vh());
        if (this.lastSystem != null && !this.lastSystem.equals(system)) {
            stripThinking();
            this.host.trace("system prompt changed; earlier thinking removed");
        }
        this.lastSystem = system;
        boolean z = false;
        boolean z2 = false;
        int i = 0;
        for (int i2 = 1; i2 <= this.cfg.maxSteps; i2++) {
            checkStop();
            this.steps = i2;
            this.host.progress(i2, i2 == 1 ? "يفكّر في الخطوة الأولى…" : "يفكّر في الخطوة التالية…");
            JSONObject call = call(system, !z);
            String optString = call.optString("stop_reason", "");
            JSONArray optJSONArray = call.optJSONArray("content");
            if (optJSONArray == null) {
                optJSONArray = new JSONArray();
            }
            if ("refusal".equals(optString)) {
                dropRefusedTask(call);
                throw new Problem(refusal(call));
            }
            if ("max_tokens".equals(optString) || "model_context_window_exceeded".equals(optString)) {
                throw new Problem("انقطع ردّ النموذج قبل أن يكتمل. اختر «سريع» في «مستوى التفكير» من الإعدادات، أو ابدأ محادثة جديدة، ثم أعد المحاولة.");
            }
            ArrayList arrayList = new ArrayList();
            ArrayList arrayList2 = new ArrayList();
            for (int i3 = 0; i3 < optJSONArray.length(); i3++) {
                JSONObject optJSONObject = optJSONArray.optJSONObject(i3);
                if (optJSONObject != null) {
                    String optString2 = optJSONObject.optString("type");
                    if ("text".equals(optString2) && optJSONObject.optString("text").trim().length() > 0) {
                        arrayList.add(optJSONObject.optString("text").trim());
                    } else if ("tool_use".equals(optString2)) {
                        arrayList2.add(optJSONObject);
                    }
                }
            }
            if ("pause_turn".equals(optString) && arrayList2.isEmpty() && optJSONArray.length() > 0) {
                addAssistant(optJSONArray);
            } else if (arrayList2.isEmpty()) {
                checkStop();
                if (arrayList.isEmpty()) {
                    i++;
                    if (i > 2) {
                        throw new Problem("لم يصل ردّ مفهوم من النموذج. أعد المحاولة.");
                    }
                    if (optJSONArray.length() > 0) {
                        addAssistant(optJSONArray);
                    }
                    this.messages.add(message("user", new JSONArray().put(textBlock(NUDGE))));
                    this.host.trace("empty reply (stop=" + optString + "); asked the model to continue");
                } else if (z && !z2) {
                    z2 = true;
                    addAssistant(optJSONArray);
                    Iterator it = arrayList.iterator();
                    while (it.hasNext()) {
                        this.host.emit("note", (String) it.next());
                    }
                    this.messages.add(message("user", new JSONArray().put(textBlock(FINISH))));
                    this.host.trace("reply without a tool call in mid-task; asked for done or the next action");
                } else {
                    addAssistant(optJSONArray);
                    StringBuilder sb = new StringBuilder();
                    Iterator it2 = arrayList.iterator();
                    while (it2.hasNext()) {
                        String str = (String) it2.next();
                        sb.append(sb.length() > 0 ? "\n" : "").append(str);
                    }
                    outcome.status = "done";
                    outcome.message = sb.toString();
                    outcome.stay = false;
                    this.host.emit("done", outcome.message);
                    return;
                }
            } else {
                addAssistant(optJSONArray);
                Iterator it3 = arrayList.iterator();
                while (it3.hasNext()) {
                    this.host.emit("note", (String) it3.next());
                }
                JSONArray jSONArray = new JSONArray();
                Result result = null;
                InterruptedException interruptedException = null;
                Problem problem = null;
                boolean z3 = z;
                for (int i4 = 0; i4 < arrayList2.size(); i4++) {
                    JSONObject jSONObject = (JSONObject) arrayList2.get(i4);
                    if (interruptedException != null || problem != null || this.host.stopped()) {
                        jSONArray.put(bareResult(jSONObject, "Not executed: the task was stopped."));
                    } else if (i4 > 0) {
                        jSONArray.put(bareResult(jSONObject, "Not executed: only one action per turn. Decide again from the new screen."));
                    } else {
                        String optString3 = jSONObject.optString("name");
                        JSONObject optJSONObject2 = jSONObject.optJSONObject("input");
                        if (optJSONObject2 == null) {
                            optJSONObject2 = new JSONObject();
                        }
                        try {
                            String signature = signature(this.screen);
                            Result exec = exec(optString3, optJSONObject2);
                            z3 = true;
                            jSONArray.put(toolResult(jSONObject, exec, signature));
                            if (exec.done) {
                                result = exec;
                            }
                            String res;
                            if ("ask_user".equals(optString3) && exec.text.startsWith("The user answered: ")) {
                                res = "answered (" + (exec.text.length() - 19) + " chars)";
                            } else if ("tap".equals(optString3) && !exec.error) {
                                res = "tapped";
                            } else {
                                res = shorten(exec.text, 140);
                            }
                            this.host.trace("tool " + brief(optString3, optJSONObject2) + " -> " + (exec.error ? "ERROR " : "") + res + (exec.observe ? " | " + (this.screen.own ? "own window" : this.screen.pkg + ", " + this.screen.nodes.size() + " elements") : ""));
                        } catch (InterruptedException e) {
                            jSONArray.put(bareResult(jSONObject, "Stopped by the user."));
                            interruptedException = e;
                        } catch (Problem e2) {
                            jSONArray.put(bareResult(jSONObject, "The phone could not be reached."));
                            problem = e2;
                        } catch (RuntimeException e3) {
                            this.host.trace("tool " + optString3 + " crashed: " + stack(e3));
                            jSONArray.put(bareResult(jSONObject, "Tool failed: " + e3));
                        }
                    }
                }
                this.messages.add(message("user", jSONArray));
                prune();
                if (interruptedException != null) {
                    throw interruptedException;
                }
                if (problem != null) {
                    throw problem;
                }
                if (result != null) {
                    outcome.status = "done";
                    outcome.message = result.message;
                    outcome.stay = result.stay;
                    this.host.emit("done", result.message);
                    return;
                }
                z = z3;
            }
        }
        String str2 = "توقّفت بعد " + this.cfg.maxSteps + " خطوة دون إكمال المهمة. أرسل «أكمل» للمتابعة، أو ارفع الحد من الإعدادات.";
        this.host.emit("error", str2);
        outcome.message = str2;
    }
}
