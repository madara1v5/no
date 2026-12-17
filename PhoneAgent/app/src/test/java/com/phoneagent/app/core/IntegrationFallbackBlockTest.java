package com.phoneagent.app.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/* A "fallback" block kept in history is sent only together with the fallback beta header. */
public class IntegrationFallbackBlockTest {

    private static List<JSONObject> history() throws Exception {
        List<JSONObject> l = new ArrayList<JSONObject>();
        l.add(new JSONObject().put("role", "user").put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", "hi"))));
        JSONArray c = new JSONArray()
                .put(new JSONObject().put("type", "fallback").put("from", new JSONObject().put("model", "a")).put("to", new JSONObject().put("model", "b")))
                .put(new JSONObject().put("type", "text").put("text", "ok"));
        l.add(new JSONObject().put("role", "assistant").put("content", c));
        l.add(new JSONObject().put("role", "user").put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", "next"))));
        return l;
    }

    @Test
    public void fallbackBlockDroppedOnlyWithoutHeader() throws Exception {
        Config c = new Config(new JSONObject().put("apiKey", "k").put("model", "claude-opus-5-5"));
        List<JSONObject> h = history();
        JSONObject with = new JSONObject(new String(ClaudeClient.body(c, "s", null, h, 100, false, true, true), "UTF-8"));
        assertEquals(2, with.getJSONArray("messages").getJSONObject(1).getJSONArray("content").length());
        JSONObject without = new JSONObject(new String(ClaudeClient.body(c, "s", null, h, 100, false, true, false), "UTF-8"));
        JSONArray sent = without.getJSONArray("messages").getJSONObject(1).getJSONArray("content");
        assertEquals(1, sent.length());
        assertEquals("text", sent.getJSONObject(0).getString("type"));
        // the stored history itself is unchanged
        assertEquals(2, h.get(1).getJSONArray("content").length());
        // no cache_control left behind on the stored history
        assertEquals(false, h.get(2).getJSONArray("content").getJSONObject(0).has("cache_control"));
    }

    @Test
    public void messagesWithoutFallbackAreNotCopied() throws Exception {
        JSONObject m = new JSONObject().put("role", "assistant").put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", "x")));
        assertSame(m, ClaudeClient.withoutFallback(m));
    }
}
