package com.phoneagent.app.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;

public class P4ClaudeClientTest {
    /* Each handler call gets the 1-based request number and the request body; returns {status, body} or sleeps. */
    interface Responder {
        Object[] respond(int n, JSONObject body) throws Exception;
    }

    private HttpServer server;
    private final AtomicInteger count = new AtomicInteger();
    private final List<JSONObject> bodies = Collections.synchronizedList(new ArrayList<JSONObject>());
    private final List<String> betas = Collections.synchronizedList(new ArrayList<String>());

    private String start(final Responder r) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", (HttpExchange ex) -> {
            try {
                InputStream in = ex.getRequestBody();
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int k;
                while ((k = in.read(b)) > 0) {
                    bo.write(b, 0, k);
                }
                JSONObject body = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
                bodies.add(body);
                String beta = ex.getRequestHeaders().getFirst("anthropic-beta");
                betas.add(beta == null ? "" : beta);
                Object[] res = r.respond(count.incrementAndGet(), body);
                byte[] out = ((String) res[1]).getBytes("UTF-8");
                ex.sendResponseHeaders((Integer) res[0], out.length);
                OutputStream os = ex.getResponseBody();
                os.write(out);
                os.close();
            } catch (Exception e) {
                ex.close();
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @After
    public void stop() {
        ClaudeClient.readTimeoutForTest = 0;
        ClaudeClient.fallbackAnyHostForTest = false;
        if (server != null) {
            server.stop(0);
        }
    }

    private static Object[] ok() {
        return new Object[] {200, "{\"content\":[{\"type\":\"text\",\"text\":\"ok\"}],\"stop_reason\":\"end_turn\"}"};
    }

    private static Object[] err(int status, String msg) throws Exception {
        return new Object[] {status, new JSONObject().put("type", "error")
                .put("error", new JSONObject().put("type", "invalid_request_error").put("message", msg)).toString()};
    }

    private static Config cfg(String base, String model) throws Exception {
        return new Config(new JSONObject().put("apiKey", "k").put("baseUrl", base).put("model", model));
    }

    private static List<JSONObject> msgs() throws Exception {
        List<JSONObject> l = new ArrayList<JSONObject>();
        l.add(new JSONObject().put("role", "user").put("content",
                new JSONArray().put(new JSONObject().put("type", "text").put("text", "hi"))));
        return l;
    }

    @Test
    public void signatureErrorIsThrownWithoutPlainRetry() throws Exception {
        String base = start((n, body) -> err(400, "messages.1.content.0: Invalid `signature` in `thinking` block"));
        ClaudeClient c = new ClaudeClient();
        try {
            c.send(cfg(base, "claude-sonnet-5-5"), "sys", null, msgs(), 2048, null);
            fail("expected ApiException");
        } catch (ClaudeClient.ApiException e) {
            assertEquals(400, e.status);
            assertTrue(e.detail.contains("signature"));
        }
        assertEquals(1, count.get());
        assertEquals("full", c.mode());
    }

    @Test
    public void differentConversationErrorIsThrownWithoutPlainRetry() throws Exception {
        String base = start((n, body) -> err(400, "thinking block was produced in a different conversation"));
        ClaudeClient c = new ClaudeClient();
        try {
            c.send(cfg(base, "claude-sonnet-5-5"), "sys", null, msgs(), 2048, null);
            fail("expected ApiException");
        } catch (ClaudeClient.ApiException e) {
            assertEquals(400, e.status);
        }
        assertEquals(1, count.get());
    }

    @Test
    public void otherBadRequestStillTriesPlainShape() throws Exception {
        String base = start((n, body) -> n == 1 ? err(400, "tool_choice: unexpected field") : ok());
        ClaudeClient c = new ClaudeClient();
        c.send(cfg(base, "claude-sonnet-5-5"), "sys", null, msgs(), 2048, null);
        assertEquals(2, count.get());
        assertEquals("plain", c.mode());
        assertTrue(bodies.get(1).get("system") instanceof String);
    }

    @Test
    public void effortFlagResetsWhenModelChanges() throws Exception {
        String base = start((n, body) -> n == 1 ? err(400, "output_config.effort: not supported on this model") : ok());
        ClaudeClient c = new ClaudeClient();
        c.send(cfg(base, "claude-haiku-4-5"), "sys", null, msgs(), 2048, null);
        assertEquals(2, count.get());
        assertTrue(bodies.get(0).has("output_config"));
        assertFalse(bodies.get(1).has("output_config"));
        assertEquals("full, no effort", c.mode());
        // same model: the flag sticks
        c.send(cfg(base, "claude-haiku-4-5"), "sys", null, msgs(), 2048, null);
        assertFalse(bodies.get(2).has("output_config"));
        // another model: output_config is sent again
        c.send(cfg(base, "claude-sonnet-5-5"), "sys", null, msgs(), 2048, null);
        assertTrue(bodies.get(3).has("output_config"));
        assertEquals("full", c.mode());
    }

    @Test
    public void plainFlagResetsWhenModelChanges() throws Exception {
        String base = start((n, body) -> n == 1 ? err(400, "unexpected field") : ok());
        ClaudeClient c = new ClaudeClient();
        c.send(cfg(base, "custom-x"), "sys", null, msgs(), 2048, null);
        assertEquals("plain", c.mode());
        c.send(cfg(base, "claude-sonnet-5-5"), "sys", null, msgs(), 2048, null);
        assertEquals("full", c.mode());
        assertTrue(bodies.get(2).get("system") instanceof JSONArray);
    }

    @Test
    public void fallbackOnlyForClaudeApiAndSupportedModels() throws Exception {
        assertTrue(ClaudeClient.fallbackModel(cfg("https://api.anthropic.com", "claude-sonnet-5-5")));
        assertTrue(ClaudeClient.fallbackModel(cfg("https://api.anthropic.com/", "claude-opus-5-5")));
        assertTrue(ClaudeClient.fallbackModel(cfg("https://api.anthropic.com", "claude-fable-5-2")));
        assertTrue(ClaudeClient.fallbackModel(cfg("https://api.anthropic.com", "claude-fable-5-1")));
        assertTrue(ClaudeClient.fallbackModel(cfg("https://api.anthropic.com", "claude-opus-5")));
        assertFalse(ClaudeClient.fallbackModel(cfg("https://api.anthropic.com", "claude-haiku-4-5")));
        assertFalse(ClaudeClient.fallbackModel(cfg("https://api.anthropic.com", "claude-haiku-5-5")));
        assertFalse(ClaudeClient.fallbackModel(cfg("https://proxy.example.com", "claude-sonnet-5-5")));
        assertFalse(ClaudeClient.fallbackModel(cfg("http://127.0.0.1:1", "claude-sonnet-5-5")));
        assertFalse(ClaudeClient.fallbackModel(cfg("not a url", "claude-sonnet-5-5")));
    }

    @Test
    public void bodyCarriesFallbacksOnlyInFullShape() throws Exception {
        Config c = cfg("https://api.anthropic.com", "claude-sonnet-5-5");
        JSONObject full = new JSONObject(new String(ClaudeClient.body(c, "s", null, msgs(), 100, false, true, true), "UTF-8"));
        assertEquals("default", full.getString("fallbacks"));
        JSONObject noFb = new JSONObject(new String(ClaudeClient.body(c, "s", null, msgs(), 100, false, true, false), "UTF-8"));
        assertFalse(noFb.has("fallbacks"));
        JSONObject plain = new JSONObject(new String(ClaudeClient.body(c, "s", null, msgs(), 100, true, false, true), "UTF-8"));
        assertFalse(plain.has("fallbacks"));
        assertFalse(plain.has("output_config"));
    }

    @Test
    public void noFallbackHeaderForLocalServer() throws Exception {
        String base = start((n, body) -> ok());
        new ClaudeClient().send(cfg(base, "claude-sonnet-5-5"), "sys", null, msgs(), 2048, null);
        assertEquals("", betas.get(0));
        assertFalse(bodies.get(0).has("fallbacks"));
    }

    @Test
    public void fallbackSentWithBetaHeaderOnSupportedModel() throws Exception {
        String base = start((n, body) -> ok());
        ClaudeClient.fallbackAnyHostForTest = true;
        ClaudeClient c = new ClaudeClient();
        c.send(cfg(base, "claude-sonnet-5-5"), "sys", null, msgs(), 2048, null);
        assertEquals("server-side-fallback-2026-07-01", betas.get(0));
        assertEquals("default", bodies.get(0).getString("fallbacks"));
        // haiku: never
        c.send(cfg(base, "claude-haiku-5-5"), "sys", null, msgs(), 2048, null);
        assertEquals("", betas.get(1));
        assertFalse(bodies.get(1).has("fallbacks"));
    }

    @Test
    public void rejectedFallbackIsDroppedOnceKeepingFullShape() throws Exception {
        String base = start((n, body) -> body.has("fallbacks") ? err(400, "fallbacks: Extra inputs are not permitted") : ok());
        ClaudeClient.fallbackAnyHostForTest = true;
        ClaudeClient c = new ClaudeClient();
        c.send(cfg(base, "claude-sonnet-5-5"), "sys", null, msgs(), 2048, null);
        assertEquals(2, count.get());
        assertEquals("", betas.get(1));
        assertFalse(bodies.get(1).has("fallbacks"));
        assertTrue(bodies.get(1).has("output_config"));
        assertEquals("full", c.mode());
        // the flag sticks for the same model
        c.send(cfg(base, "claude-sonnet-5-5"), "sys", null, msgs(), 2048, null);
        assertEquals(3, count.get());
        assertFalse(bodies.get(2).has("fallbacks"));
        // and is cleared when the model changes
        c.send(cfg(base, "claude-opus-5-5"), "sys", null, msgs(), 2048, null);
        assertTrue(bodies.get(3).has("fallbacks"));
    }

    @Test
    public void readTimeoutScalesWithMaxTokens() {
        assertEquals(120240, ClaudeClient.readTimeoutMs(16));
        assertEquals(240000, ClaudeClient.readTimeoutMs(8000));
        assertEquals(360000, ClaudeClient.readTimeoutMs(16000));
        assertEquals(420000, ClaudeClient.readTimeoutMs(20000));
        assertEquals(600000, ClaudeClient.readTimeoutMs(128000));
    }

    @Test
    public void readTimeoutAfterSendIsNotResent() throws Exception {
        String base = start((n, body) -> {
            Thread.sleep(1500);
            return ok();
        });
        ClaudeClient.readTimeoutForTest = 300;
        ClaudeClient c = new ClaudeClient();
        try {
            c.send(cfg(base, "claude-sonnet-5-5"), "sys", null, msgs(), 2048, null);
            fail("expected ApiException");
        } catch (ClaudeClient.ApiException e) {
            assertEquals("timeout", e.type);
            assertTrue(e.getMessage().contains("مستوى التفكير"));
        }
        Thread.sleep(200);
        assertEquals(1, count.get());
    }

    @Test
    public void notFoundMentionsCustomBaseUrl() throws Exception {
        String base = start((n, body) -> err(404, "model: not found"));
        try {
            new ClaudeClient().send(cfg(base, "claude-sonnet-5-5"), "sys", null, msgs(), 2048, null);
            fail("expected ApiException");
        } catch (ClaudeClient.ApiException e) {
            assertEquals(404, e.status);
            assertTrue(e.getMessage().contains("عنوان خادم API"));
            assertTrue(e.getMessage().contains(base));
        }
    }

    @Test
    public void configStripsV1AndClampsMaxTokens() throws Exception {
        assertEquals("https://proxy.example.com", cfg("https://proxy.example.com/v1", "m").baseUrl);
        assertEquals("https://proxy.example.com", cfg("https://proxy.example.com/v1/", "m").baseUrl);
        assertEquals("https://proxy.example.com/api", cfg("https://proxy.example.com/api/v1//", "m").baseUrl);
        assertEquals(Config.DEFAULT_BASE, cfg("https://api.anthropic.com/v1", "m").baseUrl);
        assertEquals("https://proxy.example.com/v10", cfg("https://proxy.example.com/v10", "m").baseUrl);
        assertEquals(16000, new Config(new JSONObject().put("maxTokens", 32000)).maxTokens);
        assertEquals(1024, new Config(new JSONObject().put("maxTokens", 10)).maxTokens);
        assertEquals(12000, new Config(new JSONObject().put("maxTokens", 12000)).maxTokens);
    }
}
