package com.phoneagent.app.core;

import static com.phoneagent.app.core.P1AgentTest.call;
import static com.phoneagent.app.core.P1AgentTest.done;
import static com.phoneagent.app.core.P1AgentTest.node;
import static com.phoneagent.app.core.P1AgentTest.screen;
import static com.phoneagent.app.core.P1AgentTest.toolResult;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Auto-reply core: ReplyBudget, MemoryCustomerStore, Config defaults and the reply-mode agent rules. */
public class AutoReplyCoreTest {

    static final long DAY = 86400000L;
    static final long HOUR = 3600000L;
    /** 2026-12-17 00:00 UTC, a day boundary. */
    static final long T0 = 1797465600000L;

    // ---------------------------------------------------------------- ReplyBudget

    @Test
    public void dayRolloverResetsTheTokenBudget() {
        ReplyBudget b = new ReplyBudget();
        b.addTokens(T0 + 1000, 300);
        assertEquals(300, b.tokensToday(T0 + 2000));
        assertFalse(b.canStartRun(T0 + 2000, 300));
        assertTrue(b.canStartRun(T0 + 2000, 301));
        assertEquals(0, b.tokensToday(T0 + DAY + 5));
        assertTrue(b.canStartRun(T0 + DAY + 5, 300));
    }

    @Test
    public void tokensAccumulateWithinADay() {
        ReplyBudget b = new ReplyBudget();
        b.addTokens(T0 + 1, 100);
        b.addTokens(T0 + HOUR * 5, 250);
        b.addTokens(T0 + HOUR * 5, -40);
        assertEquals(350, b.tokensToday(T0 + HOUR * 6));
    }

    @Test
    public void hourlyReplyCapSlidesOverSixtyMinutes() {
        ReplyBudget b = new ReplyBudget();
        b.recordReply(T0);
        b.recordReply(T0 + 1000);
        b.recordReply(T0 + 2000);
        assertEquals(3, b.repliesLastHour(T0 + 3000));
        assertFalse(b.canReply(T0 + 3000, 3));
        assertTrue(b.canReply(T0 + 3000, 4));
        assertEquals(1, b.repliesLastHour(T0 + HOUR + 1500));
        assertTrue(b.canReply(T0 + HOUR + 1500, 2));
        assertEquals(0, b.repliesLastHour(T0 + HOUR * 3));
    }

    @Test
    public void repliesTodayCountsUtcDays() {
        ReplyBudget b = new ReplyBudget();
        b.recordReply(T0 + 10);
        b.recordReply(T0 + DAY - 10);
        b.recordReply(T0 + DAY + 10);
        assertEquals(2, b.repliesToday(T0 + 100));
        assertEquals(1, b.repliesToday(T0 + DAY + 100));
    }

    @Test
    public void jsonRoundTripKeepsTheState() throws Exception {
        ReplyBudget b = new ReplyBudget();
        b.addTokens(T0 + 5, 1234);
        b.recordReply(T0 + HOUR);
        b.recordReply(T0 + HOUR * 2);
        String saved = b.toJson().toString();
        ReplyBudget back = new ReplyBudget(new JSONObject(saved));
        assertEquals(1234, back.tokensToday(T0 + 6));
        assertEquals(1, back.repliesLastHour(T0 + HOUR * 2 + 1));
        assertEquals(2, back.repliesToday(T0 + 6));
        assertEquals(saved, back.toJson().toString());
    }

    @Test
    public void missingOrBrokenStateStartsEmpty() throws Exception {
        assertEquals(0, new ReplyBudget(null).tokensToday(T0));
        assertEquals(0, new ReplyBudget(new JSONObject()).repliesLastHour(T0));
        ReplyBudget odd = new ReplyBudget(new JSONObject("{\"tokens\":{\"x\":5,\"2\":\"bad\"},\"replies\":[\"a\",7]}"));
        assertEquals(0, odd.tokensToday(T0));
        assertEquals(0, odd.repliesToday(T0));
    }

    @Test
    public void stateStaysBounded() throws Exception {
        ReplyBudget b = new ReplyBudget();
        for (int d = 0; d < 10; d++) {
            b.addTokens(T0 + d * DAY, 10);
        }
        b.recordReply(T0);
        b.recordReply(T0 + 9 * DAY);
        JSONObject state = b.toJson();
        JSONObject tokens = state.getJSONObject("tokens");
        assertEquals(2, tokens.length());
        // Only the reply inside the last 48 hours is kept.
        assertEquals(1, state.getJSONArray("replies").length());
        assertEquals(0, b.repliesToday(T0));
    }

    // ---------------------------------------------------------------- MemoryCustomerStore

    static MemoryCustomerStore store(final AtomicLong now) {
        return new MemoryCustomerStore(new java.util.function.LongSupplier() {
            @Override
            public long getAsLong() {
                return now.get();
            }
        });
    }

    static long localNoon() {
        return new GregorianCalendar(2026, Calendar.DECEMBER, 17, 12, 0).getTimeInMillis();
    }

    @Test
    public void unknownCustomerRecallsNothing() {
        MemoryCustomerStore s = new MemoryCustomerStore();
        assertEquals("", s.recall("Ahmed"));
        assertEquals(0, s.count());
        s.remember("  ", "ignored");
        assertEquals(0, s.count());
    }

    @Test
    public void noteIsStoredAsTimestampedLine() {
        AtomicLong now = new AtomicLong(localNoon());
        MemoryCustomerStore s = store(now);
        s.remember("Sara", "asks about delivery\nto Irbid");
        s.remember("Sara", "order 42 shipped");
        assertEquals(1, s.count());
        String[] lines = s.recall("Sara").split("\n");
        assertEquals(2, lines.length);
        assertEquals("[2026-12-17 12:00] asks about delivery to Irbid", lines[0]);
        assertEquals("[2026-12-17 12:00] order 42 shipped", lines[1]);
        assertEquals("[2026-12-17 12:00] order 42 shipped", MemoryCustomerStore.formatLine(localNoon(), "order 42 shipped"));
    }

    @Test
    public void notesAreCappedAtFifteenHundredCharacters() {
        AtomicLong now = new AtomicLong(localNoon());
        MemoryCustomerStore s = store(now);
        String last = "";
        for (int i = 0; i < 100; i++) {
            now.addAndGet(60000);
            last = "note number " + i + " " + repeat('x', 30);
            s.remember("Omar", last);
        }
        String kept = s.recall("Omar");
        assertTrue(kept.length() <= MemoryCustomerStore.MAX_CHARS);
        assertTrue(kept.length() > MemoryCustomerStore.MAX_CHARS - 100);
        assertTrue(kept.endsWith(MemoryCustomerStore.formatLine(now.get(), last)));
        assertTrue(kept.startsWith("["));
        assertFalse(kept.contains("note number 0 "));
    }

    @Test
    public void leastRecentlyUpdatedCustomerIsDroppedFirst() {
        AtomicLong now = new AtomicLong(localNoon());
        MemoryCustomerStore s = store(now);
        for (int i = 0; i < MemoryCustomerStore.MAX_CUSTOMERS; i++) {
            s.remember("c" + i, "hi");
        }
        assertEquals(MemoryCustomerStore.MAX_CUSTOMERS, s.count());
        s.remember("c0", "updated again");
        s.remember("extra", "new");
        assertEquals(MemoryCustomerStore.MAX_CUSTOMERS, s.count());
        assertFalse(s.recall("c0").isEmpty());
        assertEquals("", s.recall("c1"));
        assertFalse(s.recall("extra").isEmpty());
    }

    static String repeat(char c, int n) {
        char[] a = new char[n];
        java.util.Arrays.fill(a, c);
        return new String(a);
    }

    // ---------------------------------------------------------------- Config defaults

    @Test
    public void autoReplyDefaultsAndClamps() throws Exception {
        Config d = new Config(new JSONObject());
        assertFalse(d.autoReply);
        assertTrue(d.disclose);
        assertEquals("", d.businessInfo);
        assertEquals(5, d.intervalMinutes);
        assertEquals(12, d.maxRepliesPerHour);
        assertEquals(400000, d.dailyTokenBudget);
        Config c = new Config(new JSONObject().put("intervalMinutes", 0).put("maxRepliesPerHour", 999).put("dailyTokenBudget", 1).put("autoReply", true).put("businessInfo", "  Open 9-5  "));
        assertEquals(2, c.intervalMinutes);
        assertEquals(60, c.maxRepliesPerHour);
        assertEquals(20000, c.dailyTokenBudget);
        assertTrue(c.autoReply);
        assertEquals("Open 9-5", c.businessInfo);
        assertEquals(60, new Config(new JSONObject().put("intervalMinutes", 500)).intervalMinutes);
    }

    // ---------------------------------------------------------------- reply mode in the agent

    P1AgentTest.Server server;
    P1AgentTest.FakeHost host;
    P1AgentTest.FakeDevice device;
    Agent agent;

    @Before
    public void setUp() throws Exception {
        server = new P1AgentTest.Server();
        host = new P1AgentTest.FakeHost();
        device = new P1AgentTest.FakeDevice();
        device.screen = screen(node("Text", "hello", 0, 0, 100, 100, false));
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

    static Set<String> toolNames(JSONObject req) {
        Set<String> names = new HashSet<String>();
        JSONArray tools = req.optJSONArray("tools");
        for (int i = 0; tools != null && i < tools.length(); i++) {
            names.add(tools.optJSONObject(i).optString("name"));
        }
        return names;
    }

    static String systemText(JSONObject req) {
        Object system = req.opt("system");
        if (system instanceof String) {
            return (String) system;
        }
        StringBuilder sb = new StringBuilder();
        JSONArray parts = req.optJSONArray("system");
        for (int i = 0; parts != null && i < parts.length(); i++) {
            sb.append(parts.optJSONObject(i).optString("text")).append('\n');
        }
        return sb.toString();
    }

    /** True when the last tool_result of the request is an error. */
    static boolean lastResultIsError(JSONObject req) {
        JSONArray m = req.optJSONArray("messages");
        JSONArray c = m.optJSONObject(m.length() - 1).optJSONArray("content");
        for (int k = 0; k < c.length(); k++) {
            JSONObject b = c.optJSONObject(k);
            if ("tool_result".equals(b.optString("type"))) {
                return b.optBoolean("is_error", false);
            }
        }
        return false;
    }

    @Test
    public void replyModeOffersCustomerToolsAndNoAskUser() throws Exception {
        server.responder = (req, idx) -> done();
        Agent.Outcome o = agent.run("reply to customers", Agent.REPLY_MODE, cfg());
        assertEquals(o.message, "done", o.status);
        Set<String> names = toolNames(server.requests.get(0));
        assertFalse(names.contains("ask_user"));
        assertTrue(names.contains("remember_customer"));
        assertTrue(names.contains("recall_customer"));
        assertTrue(names.contains("log_reply"));
        assertTrue(names.contains("flag_for_owner"));
        assertTrue(names.contains("tap"));
        assertTrue(names.contains("done"));
    }

    @Test
    public void ownerTasksKeepAskUserAndNoCustomerTools() throws Exception {
        server.responder = (req, idx) -> done();
        agent.run("hello", "voice", cfg());
        Set<String> names = toolNames(server.requests.get(0));
        assertTrue(names.contains("ask_user"));
        assertFalse(names.contains("flag_for_owner"));
        assertFalse(systemText(server.requests.get(0)).contains("auto-reply mode"));
    }

    @Test
    public void replySystemPromptCarriesBusinessInfoAndDisclosure() throws Exception {
        server.responder = (req, idx) -> done();
        agent.run("reply", Agent.REPLY_MODE, cfg("businessInfo", "Open 9 to 5, delivery 3 JOD"));
        String system = systemText(server.requests.get(0));
        assertTrue(system.contains("auto-reply mode"));
        assertTrue(system.contains("Open 9 to 5, delivery 3 JOD"));
        assertTrue(system.contains("automated assistant"));
    }

    @Test
    public void disclosureRuleIsOmittedWhenSwitchedOff() throws Exception {
        server.responder = (req, idx) -> done();
        Config off = new Config(new JSONObject().put("apiKey", "k").put("baseUrl", server.base()).put("disclose", false));
        agent.run("reply", Agent.REPLY_MODE, off);
        assertFalse(systemText(server.requests.get(0)).contains("automated assistant"));
    }

    @Test
    public void businessInfoIsTruncatedTo4000Characters() throws Exception {
        server.responder = (req, idx) -> done();
        String info = repeat('x', 5000);
        agent.run("reply", Agent.REPLY_MODE, cfg("businessInfo", info));
        String system = systemText(server.requests.get(0));
        assertTrue(system.contains(repeat('x', 4000)));
        assertFalse(system.contains(repeat('x', 4001)));
    }

    @Test
    public void askUserIsRefusedWithoutBlocking() throws Exception {
        server.responder = (req, idx) -> idx == 0 ? call("ask_user", new JSONObject().put("question", "Price?"), true) : done();
        Agent.Outcome o = agent.run("reply", Agent.REPLY_MODE, cfg());
        assertEquals(o.message, "done", o.status);
        assertTrue(host.asked.isEmpty());
        JSONObject next = server.requests.get(1);
        assertTrue(lastResultIsError(next));
        assertEquals("No one can answer now. Call flag_for_owner for this customer instead, then continue.", toolResult(next));
    }

    @Test
    public void guardConfirmationIsRefusedInReplyMode() throws Exception {
        device.screen = screen(node("Button", "Buy now", 100, 100, 300, 200, true));
        server.responder = (req, idx) -> idx == 0 ? call("tap", new JSONObject().put("x", 200).put("y", 150), true) : done();
        Agent.Outcome o = agent.run("reply", Agent.REPLY_MODE, cfg());
        assertEquals(o.message, "done", o.status);
        assertTrue(host.asked.isEmpty());
        assertFalse(device.did("tap:"));
        assertTrue(toolResult(server.requests.get(1)).startsWith("Refused in auto-reply mode: this needs the owner."));
    }

    @Test
    public void confirmEveryStepIsRefusedInReplyMode() throws Exception {
        server.responder = (req, idx) -> idx == 0 ? call("press_key", new JSONObject().put("key", "back"), true) : done();
        Agent.Outcome o = agent.run("reply", Agent.REPLY_MODE, cfg("confirmMode", "every"));
        assertEquals(o.message, "done", o.status);
        assertTrue(host.asked.isEmpty());
        assertTrue(toolResult(server.requests.get(1)).startsWith("Refused in auto-reply mode: this needs the owner."));
    }

    @Test
    public void customerToolsReachTheSinkAndCountTokens() throws Exception {
        final MemoryCustomerStore store = new MemoryCustomerStore();
        final List<String> sent = new ArrayList<String>();
        final List<String> flagged = new ArrayList<String>();
        agent.setReplySink(new ReplySink() {
            public CustomerStore customers() { return store; }
            public void flag(String customer, String summary) { flagged.add(customer + ":" + summary); }
            public void sent(String customer, String text) { sent.add(customer + ":" + text); }
        });
        server.responder = (req, idx) -> {
            switch (idx) {
                case 0: return call("remember_customer", new JSONObject().put("customer", "Sara").put("note", "asks about delivery"), true);
                case 1: return call("recall_customer", new JSONObject().put("customer", "Sara"), true);
                case 2: return call("log_reply", new JSONObject().put("customer", "Sara").put("text", "Hello Sara"), true);
                case 3: return call("flag_for_owner", new JSONObject().put("customer", "Sara").put("summary", "wants a refund"), true);
                default: return done();
            }
        };
        Agent.Outcome o = agent.run("reply", Agent.REPLY_MODE, cfg());
        assertEquals(o.message, "done", o.status);
        assertEquals(1, sent.size());
        assertEquals("Sara:Hello Sara", sent.get(0));
        assertEquals(1, flagged.size());
        assertEquals("Sara:wants a refund", flagged.get(0));
        assertTrue(store.recall("Sara").contains("asks about delivery"));
        assertTrue(toolResult(server.requests.get(2)).contains("asks about delivery"));
        assertTrue(o.tokens > 0);
    }

    @Test
    public void customerToolsWithoutSinkAnswerInPlainText() throws Exception {
        server.responder = (req, idx) -> idx == 0 ? call("remember_customer", new JSONObject().put("customer", "Sara").put("note", "x"), true)
                : idx == 1 ? call("recall_customer", new JSONObject().put("customer", "Sara"), true) : done();
        Agent.Outcome o = agent.run("reply", Agent.REPLY_MODE, cfg());
        assertEquals(o.message, "done", o.status);
        assertFalse(lastResultIsError(server.requests.get(1)));
        assertFalse(lastResultIsError(server.requests.get(2)));
        assertNotNull(toolResult(server.requests.get(2)));
    }

    @Test
    public void replyRunsLeaveTheOwnersConversationAlone() throws Exception {
        server.responder = (req, idx) -> done();
        agent.run("first task", "voice", cfg());
        int before = agent.historySize();
        assertTrue(before > 0);
        server.responder = (req, idx) -> done();
        agent.run("reply", Agent.REPLY_MODE, cfg());
        JSONObject replyRequest = server.requests.get(server.requests.size() - 1);
        assertEquals(1, replyRequest.getJSONArray("messages").length());
        assertEquals(before, agent.historySize());
    }
}
