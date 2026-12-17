package com.phoneagent.app.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** P1: agent loop confirmation gates, history validity (thinking blocks) and action reliability. */
public class P1AgentTest {

    // ---------------------------------------------------------------- fakes

    interface Responder {
        Object[] respond(JSONObject request, int index) throws Exception; // {status, body}
    }

    static final class Server {
        final HttpServer http;
        final List<JSONObject> requests = Collections.synchronizedList(new ArrayList<JSONObject>());
        volatile Responder responder;

        Server() throws Exception {
            http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            http.createContext("/v1/messages", (HttpExchange ex) -> {
                try {
                    InputStream in = ex.getRequestBody();
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] b = new byte[8192];
                    int r;
                    while ((r = in.read(b)) > 0) {
                        bo.write(b, 0, r);
                    }
                    JSONObject req = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
                    int idx;
                    synchronized (requests) {
                        requests.add(req);
                        idx = requests.size() - 1;
                    }
                    Object[] out = responder.respond(req, idx);
                    byte[] body = ((String) out[1]).getBytes("UTF-8");
                    ex.getResponseHeaders().add("content-type", "application/json");
                    ex.getResponseHeaders().add("x-should-retry", "false");
                    ex.sendResponseHeaders((Integer) out[0], body.length);
                    OutputStream os = ex.getResponseBody();
                    os.write(body);
                    os.close();
                } catch (Exception e) {
                    byte[] body = ("{\"type\":\"error\",\"error\":{\"type\":\"api_error\",\"message\":\"" + e + "\"}}").getBytes("UTF-8");
                    ex.sendResponseHeaders(500, body.length);
                    ex.getResponseBody().write(body);
                    ex.close();
                }
            });
            http.start();
        }

        String base() {
            return "http://127.0.0.1:" + http.getAddress().getPort();
        }
    }

    static final class FakeHost implements Host {
        final List<String> asked = new ArrayList<String>();
        final List<String> steps = new ArrayList<String>();
        final List<String> traces = new ArrayList<String>();
        final Deque<String> answers = new ArrayDeque<String>();

        public String ask(String q, String kind) {
            asked.add(kind + ":" + q);
            String a = answers.poll();
            return a == null ? "yes" : a;
        }

        public void emit(String kind, String text) {
            if ("step".equals(kind)) {
                steps.add(text);
            }
        }

        public void progress(int i, String s) {
        }

        public boolean stopped() {
            return false;
        }

        public void trace(String s) {
            traces.add(s);
        }
    }

    static final class FakeDevice implements Device {
        Screen screen = new Screen();
        final Deque<Screen> next = new ArrayDeque<Screen>();
        int touch = 1;
        int enterResult = 1;
        boolean longClickOk = true;
        String[] resolved;
        List<String[]> apps = new ArrayList<String[]>();
        final List<String> log = new ArrayList<String>();

        boolean clickOk = true;
        public boolean click(UiNode n) { log.add("click:" + n.label); return clickOk; }
        public boolean clickAt(int x, int y) { log.add("clickAt:" + x + "," + y); return true; }
        public String deviceInfo() { return "info"; }
        public String flashlight(boolean on) { return null; }
        public String foreground() { return screen.pkg; }
        public boolean imeEnter() { return enterResult == 1; }
        public int imeEnterResult() { log.add("enter"); return enterResult; }
        public String key(String k) { log.add("key:" + k); return null; }
        public String launch(String p) { return null; }
        public List<String[]> listApps() { return apps; }
        public String openUrl(String u) { log.add("url:" + u); return null; }
        public boolean ownFront() { return false; }
        public Screen readScreen(boolean kb) { Screen s = next.poll(); if (s != null) { screen = s; } return screen; }
        public String[] resolveApp(String q) { return resolved; }
        public byte[] screenshot(int w, int h, int q) { return null; }
        public String screenshotProblem() { return null; }
        public boolean scrollNode(UiNode n, boolean f) { log.add("scrollNode:" + n.label); return true; }
        public String setText(UiNode n, String t, boolean a) { log.add("setText:" + t); return null; }
        public String setVolume(String s, int p) { return null; }
        public void settle(long ms, boolean idle) { }
        public boolean swipe(int a, int b, int c, int d, long ms) { log.add("swipe:" + a + "," + b + "," + c + "," + d); return true; }
        public boolean tap(int x, int y, long ms) { log.add("tap:" + x + "," + y + "," + ms); return true; }
        public int touchWorks() { return touch; }
        public boolean longClick(UiNode n) { log.add("longClick:" + n.label); return longClickOk; }
        public String setAlarm(int h, int m, String label) { log.add("alarm:" + h + ":" + m); return null; }
        public String setTimer(int s, String label) { log.add("timer:" + s); return null; }
        public String openSettings(String page) { log.add("settings:" + page); return null; }

        boolean did(String prefix) {
            for (String s : log) {
                if (s.startsWith(prefix)) {
                    return true;
                }
            }
            return false;
        }
    }

    static Screen screen(UiNode... nodes) {
        Screen s = new Screen();
        s.w = 1000;
        s.h = 1000;
        s.pkg = "com.test";
        s.appLabel = "Test";
        int id = 1;
        for (UiNode n : nodes) {
            n.id = id++;
            s.nodes.add(n);
        }
        return s;
    }

    static UiNode node(String cls, String label, int x1, int y1, int x2, int y2, boolean clickable) {
        UiNode n = new UiNode();
        n.cls = cls;
        n.label = label;
        n.x1 = x1;
        n.y1 = y1;
        n.x2 = x2;
        n.y2 = y2;
        n.clickable = clickable;
        return n;
    }

    // ---------------------------------------------------------------- responses

    static int ids;

    static String msg(String stop, JSONArray content) throws Exception {
        return new JSONObject().put("id", "msg_" + (ids++)).put("type", "message").put("role", "assistant")
                .put("content", content).put("stop_reason", stop)
                .put("usage", new JSONObject().put("input_tokens", 10).put("output_tokens", 5)).toString();
    }

    static JSONObject thinking() throws Exception {
        return new JSONObject().put("type", "thinking").put("thinking", "").put("signature", "sig" + (ids++));
    }

    static JSONObject toolUse(String name, JSONObject input) throws Exception {
        return new JSONObject().put("type", "tool_use").put("id", "toolu_" + (ids++)).put("name", name).put("input", input);
    }

    static Object[] call(String name, JSONObject input, boolean withThinking) throws Exception {
        JSONArray c = new JSONArray();
        if (withThinking) {
            c.put(thinking());
        }
        c.put(toolUse(name, input));
        return new Object[]{200, msg("tool_use", c)};
    }

    static Object[] done() throws Exception {
        return call("done", new JSONObject().put("message", "ok"), true);
    }

    static boolean hasThinking(JSONObject req) {
        JSONArray m = req.optJSONArray("messages");
        for (int i = 0; i < m.length(); i++) {
            JSONArray c = m.optJSONObject(i).optJSONArray("content");
            for (int k = 0; c != null && k < c.length(); k++) {
                String t = c.optJSONObject(k).optString("type");
                if ("thinking".equals(t) || "redacted_thinking".equals(t)) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean firstAssistantHasThinking(JSONObject req) {
        JSONArray m = req.optJSONArray("messages");
        for (int i = 0; i < m.length(); i++) {
            JSONObject o = m.optJSONObject(i);
            if ("assistant".equals(o.optString("role"))) {
                JSONArray c = o.optJSONArray("content");
                return c.length() > 0 && "thinking".equals(c.optJSONObject(0).optString("type"));
            }
        }
        return false;
    }

    static boolean noEmptyAssistant(JSONObject req) {
        JSONArray m = req.optJSONArray("messages");
        for (int i = 0; i < m.length(); i++) {
            JSONObject o = m.optJSONObject(i);
            if ("assistant".equals(o.optString("role")) && o.optJSONArray("content").length() == 0) {
                return false;
            }
        }
        return true;
    }

    /** Text of the tool_result in the last user message of a request. */
    static String toolResult(JSONObject req) {
        JSONArray m = req.optJSONArray("messages");
        JSONArray c = m.optJSONObject(m.length() - 1).optJSONArray("content");
        for (int k = 0; k < c.length(); k++) {
            JSONObject b = c.optJSONObject(k);
            if ("tool_result".equals(b.optString("type"))) {
                return b.optJSONArray("content").optJSONObject(0).optString("text");
            }
        }
        return "";
    }

    // ---------------------------------------------------------------- harness

    Server server;
    FakeHost host;
    FakeDevice device;
    Agent agent;

    @Before
    public void setUp() throws Exception {
        server = new Server();
        host = new FakeHost();
        device = new FakeDevice();
        device.screen = screen(node("Text", "hello", 0, 0, 100, 100, false), node("Button", "One", 0, 100, 100, 200, true), node("Button", "Two", 0, 200, 100, 300, true));
        agent = new Agent(device, host, new ClaudeClient());
    }

    @After
    public void tearDown() {
        server.http.stop(0);
    }

    Config cfg(String... kv) throws Exception {
        JSONObject o = new JSONObject().put("apiKey", "k").put("baseUrl", server.base()).put("waitIdle", false).put("settleMs", 100);
        for (int i = 0; i + 1 < kv.length; i += 2) {
            o.put(kv[i], kv[i + 1]);
        }
        return new Config(o);
    }

    /** Runs one task whose first model reply is the given tool call, then done; returns that call's tool_result text. */
    String runOne(String name, JSONObject input, Config c) throws Exception {
        final int base = server.requests.size();
        server.responder = (req, idx) -> idx == base ? call(name, input, true) : done();
        Agent.Outcome o = agent.run("do it", "voice", c);
        assertEquals(o.message, "done", o.status);
        return toolResult(server.requests.get(base + 1));
    }

    // ---------------------------------------------------------------- P1-1 thinking blocks

    @Test
    public void endlessWaitingStopsTheTaskAndTellsTheModelToAct() throws Exception {
        server.responder = (req, idx) -> call("wait", new JSONObject().put("seconds", 0.3d), true);
        Agent.Outcome o = agent.run("send the message", "voice", cfg());
        assertTrue("task stops with a clear message", o.message.contains("توقفتُ"));
        assertTrue("stops after a few waits, not after maxSteps", server.requests.size() <= 7);
        assertTrue("the model is told to stop waiting", toolResult(server.requests.get(3)).contains("Stop waiting"));
    }

    @Test
    public void systemPromptChangeStripsThinking() throws Exception {
        server.responder = (req, idx) -> done();
        agent.run("one", "voice", cfg());
        agent.run("two", "voice", cfg());
        assertTrue("same system prompt keeps thinking", hasThinking(server.requests.get(1)));
        agent.run("three", "voice", cfg("replyLang", "en"));
        JSONObject third = server.requests.get(2);
        assertFalse("changed system prompt strips thinking", hasThinking(third));
        assertTrue(noEmptyAssistant(third));
    }

    @Test
    public void rejectedSignatureIsStrippedAndRetriedOnce() throws Exception {
        server.responder = (req, idx) -> done();
        agent.run("one", "voice", cfg());
        int before = agent.historySize();
        server.responder = (req, idx) -> hasThinking(req)
                ? new Object[]{400, "{\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\",\"message\":\"messages.1.content.0: Invalid `signature` in `thinking` block. The block is bound to a different conversation.\"}}"}
                : done();
        Agent.Outcome o = agent.run("two", "voice", cfg());
        assertEquals(o.message, "done", o.status);
        assertTrue("history kept, not reset", agent.historySize() > before);
        JSONObject last = server.requests.get(server.requests.size() - 1);
        assertFalse("retried without thinking", hasThinking(last));
        boolean traced = false;
        for (String t : host.traces) {
            traced |= t.contains("thinking blocks removed");
        }
        assertTrue(traced);
    }

    @Test
    public void pruningOldScreensStripsThinking() throws Exception {
        server.responder = (req, idx) -> idx < 11 ? call("tap", new JSONObject().put("element_id", 2), true) : done();
        Agent.Outcome o = agent.run("many steps", "voice", cfg());
        assertEquals(o.message, "done", o.status);
        assertTrue("before pruning thinking is replayed", firstAssistantHasThinking(server.requests.get(3)));
        JSONObject last = server.requests.get(server.requests.size() - 1);
        assertFalse("after pruning old thinking is gone", firstAssistantHasThinking(last));
        assertTrue(noEmptyAssistant(last));
    }

    // ---------------------------------------------------------------- P1-11 refusal

    @Test
    public void refusedTaskIsRemovedFromHistory() throws Exception {
        server.responder = (req, idx) -> done();
        agent.run("one", "voice", cfg());
        int before = agent.historySize();
        server.responder = (req, idx) -> new Object[]{200, new JSONObject().put("id", "m").put("type", "message").put("role", "assistant")
                .put("content", new JSONArray()).put("stop_reason", "refusal")
                .put("stop_details", new JSONObject().put("type", "refusal").put("category", "cyber")).toString()};
        Agent.Outcome o = agent.run("two", "voice", cfg());
        assertEquals("error", o.status);
        assertEquals(before, agent.historySize());
    }

    // ---------------------------------------------------------------- P1-2 guard context

    @Test
    public void coordinateTapOnBuyButtonAsksFirst() throws Exception {
        device.screen = screen(node("Button", "Buy now", 100, 100, 300, 200, true));
        host.answers.add("no");
        String r = runOne("tap", new JSONObject().put("x", 200).put("y", 150), cfg());
        assertTrue(r, r.contains("declined"));
        assertEquals(1, host.asked.size());
        assertTrue(host.asked.get(0), host.asked.get(0).contains("Buy now") && host.asked.get(0).contains("قد يدفع"));
        assertFalse(device.did("tap:"));
    }

    @Test
    public void coordinateTapUsesTargetText() throws Exception {
        device.screen = screen(node("Text", "hello", 0, 0, 100, 100, false));
        host.answers.add("no");
        String r = runOne("tap", new JSONObject().put("x", 500).put("y", 500).put("target", "ادفع الآن"), cfg());
        assertTrue(r, r.contains("declined"));
    }

    @Test
    public void iconOnlyButtonUsesViewIdAndDesc() throws Exception {
        UiNode trash = node("ImageButton", "", 0, 0, 100, 100, true);
        trash.rid = "menu_delete";
        UiNode price = node("Button", "SAR 49.99", 0, 200, 300, 300, true);
        price.desc = "Pay";
        device.screen = screen(trash, price);
        host.answers.add("no");
        host.answers.add("no");
        assertTrue(runOne("tap", new JSONObject().put("element_id", 1), cfg()).contains("declined"));
        assertTrue(runOne("tap", new JSONObject().put("element_id", 2), cfg()).contains("declined"));
        assertTrue(host.asked.get(0).contains("قد يحذف"));
        assertTrue(host.asked.get(1).contains("قد يدفع"));
    }

    @Test
    public void genericOkShowsDialogContext() throws Exception {
        device.screen = screen(node("Text", "Delete 120 photos?", 0, 0, 1000, 100, false), node("Button", "OK", 800, 500, 1000, 600, true));
        String r = runOne("tap", new JSONObject().put("element_id", 2), cfg());
        assertTrue(r, r.startsWith("Tapped"));
        assertEquals(1, host.asked.size());
        assertTrue(host.asked.get(0), host.asked.get(0).contains("السياق على الشاشة: «Delete 120 photos?»"));
        assertTrue(device.did("tap:900,550"));
    }

    @Test
    public void plainTapNeedsNoConfirmation() throws Exception {
        String r = runOne("tap", new JSONObject().put("element_id", 2), cfg());
        assertTrue(r, r.startsWith("Tapped One"));
        assertEquals(0, host.asked.size());
    }

    @Test
    public void coordinateGenericOkUsesTargetForContext() throws Exception {
        device.screen = screen(node("Text", "Delete 120 photos?", 0, 0, 1000, 100, false));
        String r = runOne("tap", new JSONObject().put("x", 500).put("y", 500).put("target", "OK"), cfg());
        assertTrue(r, r.startsWith("Tapped"));
        assertEquals(1, host.asked.size());
        assertTrue(host.asked.get(0), host.asked.get(0).contains("Delete 120 photos?"));
    }

    // ---------------------------------------------------------------- P1-4 re-check after approval

    @Test
    public void approvedTapFailsWhenItemMoved() throws Exception {
        device.screen = screen(node("Button", "حذف", 0, 100, 200, 200, true));
        device.next.add(device.screen); // observe() at task start
        device.next.add(screen(node("Button", "حذف", 0, 300, 200, 400, true)));
        String r = runOne("tap", new JSONObject().put("element_id", 1), cfg());
        assertTrue(r, r.contains("moved or disappeared"));
        assertFalse(device.did("tap:"));
    }

    @Test
    public void approvedTapUsesFreshPosition() throws Exception {
        device.screen = screen(node("Button", "حذف", 0, 100, 200, 200, true));
        device.next.add(device.screen);
        device.next.add(screen(node("Text", "x", 0, 0, 10, 10, false), node("Button", "حذف", 0, 104, 200, 204, true)));
        String r = runOne("tap", new JSONObject().put("element_id", 1), cfg());
        assertTrue(r, r.startsWith("Tapped"));
        assertTrue(device.log.toString(), device.did("tap:100,154"));
    }

    // ---------------------------------------------------------------- P1-8 / P1-9 keyboard and long press

    @Test
    public void elementUnderKeyboardIsClickedNotTouched() throws Exception {
        Screen s = screen(node("Button", "Result", 0, 800, 500, 900, true), node("Button", "Tall", 500, 600, 1000, 900, true));
        s.keyboardTop = 700;
        device.screen = s;
        runOne("tap", new JSONObject().put("element_id", 1), cfg());
        assertTrue(device.log.toString(), device.did("click:Result"));
        assertFalse(device.did("tap:"));
        device.log.clear();
        runOne("tap", new JSONObject().put("element_id", 2), cfg());
        assertTrue(device.log.toString(), device.did("tap:750,650"));
    }

    @Test
    public void renderMarksNodesUnderKeyboard() throws Exception {
        Screen s = screen(node("Button", "Result", 0, 800, 500, 900, true));
        s.keyboardTop = 700;
        device.screen = s;
        server.responder = (req, idx) -> done();
        agent.run("look", "voice", cfg());
        String first = server.requests.get(0).getJSONArray("messages").getJSONObject(0).getJSONArray("content").getJSONObject(1).getString("text");
        assertTrue(first, first.contains("under_keyboard"));
    }

    @Test
    public void longPressUsesLongClickWhenTouchesAreLost() throws Exception {
        device.touch = 0;
        runOne("tap", new JSONObject().put("element_id", 2).put("long_press", true), cfg());
        assertTrue(device.log.toString(), device.did("longClick:One"));
        assertFalse(device.did("tap:"));
    }

    @Test
    public void longPressFallsBackToGesture() throws Exception {
        device.touch = 0;
        device.longClickOk = false;
        runOne("tap", new JSONObject().put("element_id", 2).put("long_press", true), cfg());
        assertTrue(device.log.toString(), device.did("tap:50,150,750"));
    }

    // ---------------------------------------------------------------- P1-3 / P1-5 typing

    @Test
    public void enterNextToPayButtonAsksFirst() throws Exception {
        UiNode cvv = node("EditText", "CVV", 0, 0, 500, 100, false);
        cvv.editable = true;
        cvv.flags.add("focused");
        device.screen = screen(cvv, node("Button", "Pay now", 0, 500, 500, 600, true));
        host.answers.add("no");
        String r = runOne("type_text", new JSONObject().put("text", "123").put("press_enter", true), cfg());
        assertTrue(r, r.contains("declined pressing enter"));
        assertFalse(device.did("setText"));
    }

    @Test
    public void searchFieldEnterNeedsNoConfirmation() throws Exception {
        UiNode q = node("EditText", "Search", 0, 0, 500, 100, false);
        q.editable = true;
        q.flags.add("focused");
        device.screen = screen(q, node("Button", "Buy", 0, 500, 500, 600, true));
        String r = runOne("type_text", new JSONObject().put("text", "shoes").put("press_enter", true), cfg());
        assertTrue(r, r.startsWith("Typed"));
        assertEquals(0, host.asked.size());
    }

    @Test
    public void multiLineEnterReportsNothingSent() throws Exception {
        device.enterResult = 2;
        String r = runOne("type_text", new JSONObject().put("text", "hi").put("press_enter", true), cfg());
        assertTrue(r, r.contains("multi-line") && r.contains("Send button"));
        String k = runOne("press_key", new JSONObject().put("key", "enter"), cfg());
        assertTrue(k, k.contains("multi-line"));
    }

    @Test
    public void passwordFieldConfirmsAndMasks() throws Exception {
        UiNode pw = node("EditText", "Password", 0, 0, 500, 100, false);
        pw.editable = true;
        pw.flags.add("password");
        device.screen = screen(pw);
        runOne("type_text", new JSONObject().put("text", "s3cret!").put("element_id", 1), cfg());
        assertEquals(1, host.asked.size());
        assertTrue(host.asked.get(0).contains("كلمة مرور"));
        assertTrue(host.steps.toString(), host.steps.contains("كتابة كلمة مرور"));
        for (String s : host.steps) {
            assertFalse(s.contains("s3cret"));
        }
        host.answers.add("no");
        String r = runOne("type_text", new JSONObject().put("text", "x").put("element_id", 1), cfg());
        assertTrue(r.contains("declined typing"));
    }

    @Test
    public void nonEditableTargetNextToFocusedPasswordConfirms() throws Exception {
        UiNode pw = node("EditText", "", 0, 0, 500, 100, false);
        pw.editable = true;
        pw.flags.add("focused");
        pw.flags.add("password");
        device.screen = screen(pw, node("Text", "Password", 0, 100, 500, 200, false));
        host.answers.add("no");
        String r = runOne("type_text", new JSONObject().put("text", "s3cret").put("element_id", 2), cfg());
        assertTrue(r, r.contains("declined typing"));
        assertFalse(device.did("setText"));
    }

    @Test
    public void keyboardKeyIsTouchedWhenClickFailsAndKeysAreRead() throws Exception {
        Screen s = screen(node("Key", "a", 0, 800, 100, 900, true));
        s.keyboardTop = 700;
        device.screen = s;
        device.clickOk = false;
        Config kb = new Config(new JSONObject().put("apiKey", "k").put("baseUrl", server.base()).put("waitIdle", false).put("settleMs", 100).put("includeKeyboard", true));
        assertTrue(kb.includeKeyboard);
        String r = runOne("tap", new JSONObject().put("element_id", 1), kb);
        assertTrue(r, r.startsWith("Tapped"));
        assertTrue(device.log.toString(), device.did("tap:50,850"));
        device.log.clear();
        r = runOne("tap", new JSONObject().put("element_id", 1), cfg());
        assertTrue(r, r.contains("under the on-screen keyboard"));
        assertFalse(device.did("tap:"));
    }

    @Test
    public void digitsAndAnswersAreMasked() throws Exception {
        runOne("type_text", new JSONObject().put("text", "4821"), cfg());
        assertTrue(host.steps.toString(), host.steps.contains("كتابة نص (4 حرفاً)"));
        host.answers.add("98765");
        String r = runOne("ask_user", new JSONObject().put("question", "code?"), cfg());
        assertTrue(r.contains("98765"));
        for (String t : host.traces) {
            assertFalse(t, t.contains("98765"));
        }
    }

    // ---------------------------------------------------------------- P1-6 / P1-12 / P1-10 / P1-15

    @Test
    public void ussdCodeNeedsConfirmation() throws Exception {
        host.answers.add("no");
        String r = runOne("open_url", new JSONObject().put("url", "tel:*133*0500000000*50%23"), cfg());
        assertTrue(r, r.contains("declined this service code"));
        assertTrue(host.asked.get(0), host.asked.get(0).contains("*133*0500000000*50#"));
        assertFalse(device.did("url:"));
        host.asked.clear();
        runOne("open_url", new JSONObject().put("url", "tel:+966500000000"), cfg());
        assertEquals(0, host.asked.size());
        assertTrue(device.did("url:tel:+966500000000"));
    }

    @Test
    public void slideToPayAsksFirst() throws Exception {
        device.screen = screen(node("View", "Slide to pay", 0, 800, 1000, 900, true));
        host.answers.add("no");
        String r = runOne("swipe", new JSONObject().put("x1", 50).put("y1", 850).put("x2", 950).put("y2", 850), cfg());
        assertTrue(r, r.contains("declined this swipe"));
        assertFalse(device.did("swipe:"));
    }

    @Test
    public void alarmTimerAndSettingsTools() throws Exception {
        String r = runOne("set_alarm", new JSONObject().put("hour", 7).put("minute", 5), cfg());
        assertTrue(r, r.contains("07:05"));
        assertTrue(device.did("alarm:7:5"));
        assertTrue(runOne("set_alarm", new JSONObject().put("hour", 24).put("minute", 0), cfg()).contains("hour must be"));
        assertTrue(runOne("set_timer", new JSONObject().put("seconds", 90), cfg()).contains("90-second"));
        assertTrue(device.did("timer:90"));
        assertTrue(runOne("open_settings", new JSONObject().put("page", "wifi"), cfg()).contains("wifi settings"));
        assertTrue(device.did("settings:wifi"));
        assertTrue(runOne("open_settings", new JSONObject().put("page", "nope"), cfg()).contains("Unknown settings page"));
    }

    @Test
    public void unknownAppListsClosestMatches() throws Exception {
        device.apps.add(new String[]{"WhatsApp", "com.whatsapp"});
        device.apps.add(new String[]{"Calculator", "com.calc"});
        String r = runOne("open_app", new JSONObject().put("app", "whatsap business"), cfg());
        assertTrue(r, r.contains("Closest: WhatsApp (com.whatsapp)"));
        assertFalse(r, r.contains("Calculator"));
        boolean unmute = false;
        for (String k : Prompts.KEYS) {
            unmute |= "unmute".equals(k);
        }
        assertTrue(unmute);
    }

    // ---------------------------------------------------------------- P1-14 render priority

    @Test
    public void manyTextsDoNotHideControls() throws Exception {
        UiNode[] nodes = new UiNode[201];
        for (int i = 0; i < 200; i++) {
            nodes[i] = node("Text", "line " + i, 0, i * 4, 1000, i * 4 + 4, false);
        }
        nodes[200] = node("Button", "Send", 900, 950, 1000, 1000, true);
        device.screen = screen(nodes);
        server.responder = (req, idx) -> done();
        agent.run("look", "voice", cfg());
        String first = server.requests.get(0).getJSONArray("messages").getJSONObject(0).getJSONArray("content").getJSONObject(1).getString("text");
        assertTrue(first.contains("[201] Button \"Send\""));
        assertTrue(first, first.contains("41 plain text items not listed"));
        assertTrue(first.indexOf("[159]") < first.indexOf("[201]"));
    }

    // ---------------------------------------------------------------- TreeWalker desc / actLabel

    static final class Raw implements RawNode {
        String text, desc, viewId, cls = "android.widget.TextView";
        boolean clickable;
        int[] b;
        final List<Raw> kids = new ArrayList<Raw>();

        Raw(String text, String desc, boolean clickable, int... b) {
            this.text = text;
            this.desc = desc;
            this.clickable = clickable;
            this.b = b;
        }

        public void bounds(int[] a) { System.arraycopy(b, 0, a, 0, 4); }
        public boolean checkable() { return false; }
        public boolean checked() { return false; }
        public RawNode child(int i) { return kids.get(i); }
        public int childCount() { return kids.size(); }
        public String className() { return cls; }
        public boolean clickable() { return clickable; }
        public String desc() { return desc; }
        public boolean editable() { return false; }
        public boolean enabled() { return true; }
        public boolean focused() { return false; }
        public Object handle() { return null; }
        public String hint() { return null; }
        public boolean longClickable() { return false; }
        public boolean password() { return false; }
        public boolean scrollable() { return false; }
        public boolean selected() { return false; }
        public String text() { return text; }
        public String viewId() { return viewId; }
        public boolean visible() { return true; }
    }

    @Test
    public void treeWalkerKeepsDescAndActionableAncestor() {
        Raw root = new Raw(null, null, false, 0, 0, 1000, 1000);
        Raw card = new Raw(null, null, true, 0, 0, 1000, 500);
        card.viewId = "com.shop:id/btn_checkout";
        Raw inner = new Raw("SAR 49.99", "Pay", true, 10, 10, 500, 100);
        card.kids.add(inner);
        root.kids.add(card);
        List<UiNode> out = new ArrayList<UiNode>();
        TreeWalker.collect(root, 1000, 1000, out, 100);
        UiNode found = null;
        for (UiNode n : out) {
            if (n.label.startsWith("SAR")) {
                found = n;
            }
        }
        assertNotNull(out.toString(), found);
        assertEquals("Pay", found.desc);
        assertEquals("btn_checkout", found.actLabel);
    }
}
