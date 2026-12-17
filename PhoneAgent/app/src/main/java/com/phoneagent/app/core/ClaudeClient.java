package com.phoneagent.app.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public final class ClaudeClient {
    public static final String AGENT = "phone-agent-android/2.2";
    private static final int MAX_ATTEMPTS = 6;
    private static final long MAX_WAIT_MS = 150000;
    private volatile boolean cancelled;
    private volatile HttpURLConnection current;
    private volatile boolean noEffort;
    private volatile boolean plain;
    private volatile boolean noFallback;
    /* model|baseUrl the fallback flags above were learned for; a change of either clears them. */
    private volatile String flagKey;
    /* Test hook only: when > 0, replaces the computed read timeout. */
    static volatile int readTimeoutForTest;
    /* Test hook only: lets a local test server stand in for api.anthropic.com in fallbackModel(). */
    static volatile boolean fallbackAnyHostForTest;

    public interface Listener {
        void trace(String str);

        void waiting(String str);
    }

    public static final class ApiException extends Exception {
        public final String code;
        public final String detail;
        public final String requestId;
        public final int status;
        public final String type;

        public ApiException(String str) {
            this(str, 0, "", "", "", "");
        }

        public ApiException(String str, int i, String str2, String str3, String str4, String str5) {
            super(str);
            this.status = i;
            this.type = str2 == null ? "" : str2;
            this.code = str3 == null ? "" : str3;
            this.detail = str4 == null ? "" : str4;
            this.requestId = str5 == null ? "" : str5;
        }

        private boolean says(String... strArr) {
            String lowerCase = this.detail.toLowerCase(Locale.US);
            for (String str : strArr) {
                if (lowerCase.contains(str)) {
                    return true;
                }
            }
            return false;
        }

        public boolean billing() {
            return this.status == 402 || "billing_error".equals(this.type) || this.code.contains("spend") || says("credit balance", "usage limits", "spend limit");
        }

        public boolean tooLong() {
            return this.status == 413 || (this.status == 400 && says("prompt is too long", "too many tokens", "context window", "context length"));
        }

        public boolean badRequest() {
            return (this.status != 400 || billing() || tooLong()) ? false : true;
        }
    }

    public void cancel() {
        this.cancelled = true;
        HttpURLConnection httpURLConnection = this.current;
        if (httpURLConnection != null) {
            try {
                httpURLConnection.disconnect();
            } catch (Exception e) {
            }
        }
    }

    public void reset() {
        this.cancelled = false;
    }

    public String mode() {
        return this.plain ? "plain" : this.noEffort ? "full, no effort" : "full";
    }

    static URL endpoint(String str) throws ApiException {
        try {
            URL url = new URL(str + "/v1/messages");
            String host = url.getHost() == null ? "" : url.getHost();
            boolean z = host.equals("127.0.0.1") || host.equals("localhost");
            if (!"https".equals(url.getProtocol()) && (!"http".equals(url.getProtocol()) || !z)) {
                throw new ApiException("عنوان الخادم يجب أن يبدأ بـ https://");
            }
            return url;
        } catch (MalformedURLException e) {
            throw new ApiException("عنوان الخادم غير صالح. صحّحه من الإعدادات.");
        }
    }

    private static String readAll(InputStream inputStream) throws IOException {
        if (inputStream == null) {
            return "";
        }
        try {
            ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
            byte[] bArr = new byte[8192];
            while (true) {
                int read = inputStream.read(bArr);
                if (read <= 0) {
                    String str = new String(byteArrayOutputStream.toByteArray(), "UTF-8");
                    try {
                        inputStream.close();
                        return str;
                    } catch (IOException e) {
                        return str;
                    }
                }
                byteArrayOutputStream.write(bArr, 0, read);
            }
        } catch (Throwable th) {
            try {
                inputStream.close();
            } catch (IOException e2) {
            }
            throw th;
        }
    }

    private static String clip(String str, int i) {
        if (str == null) {
            return "";
        }
        String trim = str.replaceAll("\\s+", " ").trim();
        return trim.length() > i ? trim.substring(0, i) + "…" : trim;
    }

    private static String header(HttpURLConnection httpURLConnection, String str) {
        try {
            String headerField = httpURLConnection.getHeaderField(str);
            return headerField == null ? "" : headerField.trim();
        } catch (RuntimeException e) {
            return "";
        }
    }

    private void checkCancel() throws InterruptedException {
        if (this.cancelled || Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
    }

    private void pause(long j, Listener listener, String str) throws InterruptedException {
        long currentTimeMillis = System.currentTimeMillis() + j;
        while (true) {
            checkCancel();
            long currentTimeMillis2 = currentTimeMillis - System.currentTimeMillis();
            if (currentTimeMillis2 <= 0) {
                return;
            }
            if (listener != null && str != null && j >= 2500) {
                listener.waiting(str + " بعد " + ((999 + currentTimeMillis2) / 1000) + " ث");
            }
            Thread.sleep(Math.min(1000L, currentTimeMillis2));
        }
    }

    private static long retryDelay(HttpURLConnection httpURLConnection, int i) {
        String header = header(httpURLConnection, "retry-after");
        if (header.length() > 0) {
            try {
                return Math.max(500L, (long) (Double.parseDouble(header) * 1000.0d));
            } catch (NumberFormatException e) {
            }
        }
        return Math.min(20000L, 1500 << Math.min(4, i - 1));
    }

    private static ApiException failure(Config config, int i, String str, String str2, String str3, String str4) {
        String str5;
        ApiException apiException = new ApiException("", i, str, str2, str3, str4);
        if (i == 401) {
            str5 = "مفتاح API غير صحيح أو ملغى. عدّله من الإعدادات.";
        } else if (apiException.billing()) {
            str5 = str3.toLowerCase(Locale.US).contains("credit balance") ? "رصيد حساب API غير كافٍ. اشحن الرصيد ثم أعد المحاولة." : "حساب Claude API بلغ حد الإنفاق أو فيه مشكلة فوترة. راجع صفحة Billing في Claude Console.\n" + str3;
        } else if (i == 403) {
            str5 = "هذا المفتاح لا يملك صلاحية الطلب.\n" + str3;
        } else if (i == 404) {
            str5 = "النموذج «" + config.model + "» غير متاح لهذا المفتاح. اختر نموذجاً آخر من الإعدادات.";
            if (!Config.DEFAULT_BASE.equals(config.baseUrl)) {
                str5 = str5 + "\nتحقّق أيضاً من «عنوان خادم API» في الإعدادات: " + config.baseUrl;
            }
        } else if (apiException.tooLong()) {
            str5 = "المحادثة أطول مما يستوعبه النموذج.";
        } else if (i == 429) {
            str5 = "حسابك في Claude API بلغ حد الطلبات المسموح. انتظر دقيقة ثم أعد المحاولة.\n" + str3;
        } else if (i == 400) {
            str5 = "رفض Claude API الطلب (400).\n" + str3;
        } else if (i >= 500) {
            str5 = "خوادم Claude مشغولة الآن (" + i + "). أعد المحاولة بعد قليل.";
        } else {
            str5 = "خطأ من Claude API (" + i + ").\n" + str3;
        }
        return new ApiException(str5.trim(), i, str, str2, str3, str4);
    }

    /* Long non-streaming generations (deep thinking at a large max_tokens) need more than a fixed 240 s. */
    static int readTimeoutMs(int maxTokens) {
        int t = readTimeoutForTest;
        if (t > 0) {
            return t;
        }
        return (int) Math.min(600000L, 120000L + ((long) Math.max(0, maxTokens)) * 15L);
    }

    /* Server-side refusal fallback: Claude API only, and only for models that have one (never Haiku). */
    static boolean fallbackModel(Config config) {
        String m = config.model;
        if (!("claude-sonnet-5-5".equals(m) || "claude-opus-5-5".equals(m) || "claude-fable-5-2".equals(m) || "claude-fable-5-1".equals(m) || "claude-opus-5".equals(m))) {
            return false;
        }
        if (fallbackAnyHostForTest) {
            return true;
        }
        try {
            return "api.anthropic.com".equalsIgnoreCase(endpoint(config.baseUrl).getHost());
        } catch (ApiException e) {
            return false;
        }
    }

    private JSONObject post(Config config, byte[] bArr, Listener listener, int maxTokens, boolean fb) throws ApiException, InterruptedException {
        URL endpoint = endpoint(config.baseUrl);
        long j = 0;
        int i = 0;
        for (int i2 = 1; ; i2++) {
            checkCancel();
            HttpURLConnection httpURLConnection = null;
            boolean z = false;
            boolean sent = false;
            try {
                httpURLConnection = (HttpURLConnection) endpoint.openConnection();
                this.current = httpURLConnection;
                httpURLConnection.setConnectTimeout(20000);
                httpURLConnection.setReadTimeout(readTimeoutMs(maxTokens));
                httpURLConnection.setRequestMethod("POST");
                httpURLConnection.setDoOutput(true);
                httpURLConnection.setRequestProperty("content-type", "application/json");
                httpURLConnection.setRequestProperty("accept", "application/json");
                httpURLConnection.setRequestProperty("x-api-key", config.apiKey);
                httpURLConnection.setRequestProperty("anthropic-version", "2023-06-01");
                httpURLConnection.setRequestProperty("user-agent", AGENT);
                if (fb) {
                    httpURLConnection.setRequestProperty("anthropic-beta", "server-side-fallback-2026-07-01");
                }
                OutputStream outputStream = httpURLConnection.getOutputStream();
                outputStream.write(bArr);
                outputStream.close();
                sent = true;
                int responseCode = httpURLConnection.getResponseCode();
                String header = header(httpURLConnection, "request-id");
                if (responseCode >= 200 && responseCode < 300) {
                    String readAll = readAll(httpURLConnection.getInputStream());
                    z = true;
                    try {
                        return new JSONObject(readAll);
                    } catch (JSONException e) {
                        throw new ApiException("ردّ غير مفهوم من Claude API.", responseCode, "", "", clip(readAll, 200), header);
                    }
                }
                String readAll2 = readAll(httpURLConnection.getErrorStream());
                String str = "";
                String str2 = "";
                String str3 = readAll2;
                try {
                    JSONObject jSONObject = new JSONObject(readAll2);
                    JSONObject optJSONObject = jSONObject.optJSONObject("error");
                    if (optJSONObject != null) {
                        str = optJSONObject.optString("type", "");
                        str3 = optJSONObject.optString("message").length() > 0 ? optJSONObject.optString("message") : readAll2;
                        JSONObject optJSONObject2 = optJSONObject.optJSONObject("details");
                        str2 = optJSONObject2 != null ? optJSONObject2.optString("error_code", "") : optJSONObject.optString("error_code", "");
                    }
                    if (header.length() == 0) {
                        header = jSONObject.optString("request_id", "");
                    }
                } catch (JSONException e2) {
                }
                String clip = clip(str3, 400);
                ApiException failure = failure(config, responseCode, str, str2, clip, header);
                boolean z2 = responseCode == 408 || responseCode == 409 || responseCode == 429 || responseCode >= 500;
                if ("false".equalsIgnoreCase(header(httpURLConnection, "x-should-retry"))) {
                    z2 = false;
                }
                if (failure.billing()) {
                    z2 = false;
                }
                if (responseCode == 429 && header(httpURLConnection, "retry-after").length() == 0 && i2 >= 3) {
                    z2 = false;
                }
                long retryDelay = retryDelay(httpURLConnection, i2);
                if (!z2 || i2 >= MAX_ATTEMPTS || j + retryDelay > MAX_WAIT_MS) {
                    throw failure;
                }
                if (listener != null) {
                    listener.trace("api " + responseCode + " " + str + ", retry " + i2 + " in " + retryDelay + " ms: " + clip(clip, 120));
                }
                j += retryDelay;
                pause(retryDelay, listener, responseCode == 429 ? "حد الطلبات، إعادة المحاولة" : "ازدحام الخادم، إعادة المحاولة");
            } catch (InterruptedIOException e3) {
                checkCancel();
                if (sent) {
                    /* The request reached the server: re-sending would bill the whole generation again. */
                    if (listener != null) {
                        listener.trace("api timeout after the request was sent (read timeout " + readTimeoutMs(maxTokens) + " ms), not re-sending: " + e3);
                    }
                    throw new ApiException("لم يكتمل ردّ Claude في الوقت المحدد لهذه الخطوة. قد يكون الاتصال ضعيفاً أو احتاج النموذج تفكيراً طويلاً: اختر «سريع» في «مستوى التفكير» أو نموذجاً أصغر من الإعدادات، ثم أعد المحاولة.", 0, "timeout", "", String.valueOf(e3), "");
                }
                i++;
                if (i > 1) {
                    throw new ApiException("انتهت مهلة الاتصال بخوادم Claude. تحقّق من الإنترنت ثم أعد المحاولة.", 0, "timeout", "", String.valueOf(e3), "");
                }
                if (listener != null) {
                    listener.trace("api timeout, retrying: " + e3);
                }
            } catch (IOException e4) {
                checkCancel();
                i++;
                if (i > 3) {
                    throw new ApiException("تعذّر الاتصال بخوادم Claude. تحقّق من الإنترنت. إن تكرّر ذلك أثناء المهام فقط، فنفّذ خطوات «العمل في الخلفية» من الإعدادات ← الصلاحيات.", 0, "network", "", String.valueOf(e4), "");
                }
                if (listener != null) {
                    listener.trace("api network error, retrying: " + e4);
                }
                pause(1200L * i, listener, "اتصال ضعيف، إعادة المحاولة");
            } finally {
                this.current = null;
                if (httpURLConnection != null && !z) {
                    try {
                        httpURLConnection.disconnect();
                    } catch (Exception e5) {
                    }
                }
            }
        }
    }

    private static JSONObject ephemeral() throws JSONException {
        return new JSONObject().put("type", "ephemeral");
    }

    private static JSONObject mark(List<JSONObject> list) throws JSONException {
        for (int size = list.size() - 1; size >= 0; size--) {
            JSONObject jSONObject = list.get(size);
            if ("user".equals(jSONObject.optString("role"))) {
                JSONArray optJSONArray = jSONObject.optJSONArray("content");
                if (optJSONArray == null || optJSONArray.length() == 0) {
                    return null;
                }
                JSONObject optJSONObject = optJSONArray.optJSONObject(optJSONArray.length() - 1);
                if (optJSONObject == null) {
                    return null;
                }
                String optString = optJSONObject.optString("type");
                if (!"text".equals(optString) && !"image".equals(optString) && !"tool_result".equals(optString)) {
                    return null;
                }
                optJSONObject.put("cache_control", ephemeral());
                return optJSONObject;
            }
        }
        return null;
    }

    /* A "fallback" content block (left by a server-side fallback) is only understood with the fallback beta header.
       When this request goes without it (other model or server, fallback switched off), send a copy without those blocks. */
    static JSONObject withoutFallback(JSONObject message) throws JSONException {
        JSONArray content = "assistant".equals(message.optString("role")) ? message.optJSONArray("content") : null;
        if (content == null) {
            return message;
        }
        JSONArray kept = null;
        for (int k = 0; k < content.length(); k++) {
            JSONObject block = content.optJSONObject(k);
            if (block != null && "fallback".equals(block.optString("type"))) {
                if (kept == null) {
                    kept = new JSONArray();
                    for (int j = 0; j < k; j++) {
                        kept.put(content.opt(j));
                    }
                }
            } else if (kept != null) {
                kept.put(content.opt(k));
            }
        }
        if (kept == null) {
            return message;
        }
        if (kept.length() == 0) {
            kept.put(new JSONObject().put("type", "text").put("text", "(no reply)"));
        }
        JSONObject copy = new JSONObject();
        Iterator<String> keys = message.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            copy.put(key, message.opt(key));
        }
        copy.put("content", kept);
        return copy;
    }

    static byte[] body(Config config, String str, JSONArray jSONArray, List<JSONObject> list, int i, boolean z, boolean z2, boolean fb) throws ApiException {
        JSONObject jSONObject3 = null;
        try {
            JSONObject jSONObject = new JSONObject();
            jSONObject.put("model", config.model);
            jSONObject.put("max_tokens", i);
            if (z) {
                jSONObject.put("system", str);
            } else {
                jSONObject.put("system", new JSONArray().put(new JSONObject().put("type", "text").put("text", str).put("cache_control", ephemeral())));
            }
            if (jSONArray != null) {
                jSONObject.put("tools", jSONArray);
            }
            if (!z) {
                if (jSONArray != null) {
                    jSONObject.put("tool_choice", new JSONObject().put("type", "auto").put("disable_parallel_tool_use", true));
                }
                if (z2) {
                    jSONObject.put("output_config", new JSONObject().put("effort", config.effort));
                }
                if (fb) {
                    jSONObject.put("fallbacks", "default");
                }
            }
            JSONArray jSONArray2 = new JSONArray();
            for (JSONObject jSONObject4 : list) {
                jSONArray2.put(fb ? jSONObject4 : withoutFallback(jSONObject4));
            }
            jSONObject.put("messages", jSONArray2);
            if (!z) {
                jSONObject3 = mark(list);
            }
            String jSONObject2 = jSONObject.toString();
            if (jSONObject2 == null) {
                throw new ApiException("تعذّر تجهيز الطلب.");
            }
            return jSONObject2.getBytes("UTF-8");
        } catch (JSONException e) {
            throw new ApiException("تعذّر تجهيز الطلب: " + e.getMessage());
        } catch (UnsupportedEncodingException e2) {
            throw new ApiException("تعذّر تجهيز الطلب.");
        } finally {
            if (jSONObject3 != null) {
                jSONObject3.remove("cache_control");
            }
        }
    }

    public JSONObject send(Config config, String str, JSONArray jSONArray, List<JSONObject> list, int i, Listener listener) throws ApiException, InterruptedException {
        String key = config.model + "|" + config.baseUrl;
        if (!key.equals(this.flagKey)) {
            /* The fallback flags were learned for another model or server; start from the full shape again. */
            this.noEffort = false;
            this.plain = false;
            this.noFallback = false;
            this.flagKey = key;
        }
        boolean fb = !this.plain && !this.noFallback && fallbackModel(config);
        try {
            return post(config, body(config, str, jSONArray, list, i, this.plain, !this.noEffort, fb), listener, i, fb);
        } catch (ApiException e) {
            if (this.plain) {
                throw e;
            }
            boolean bad = e.badRequest();
            String lowerCase = e.detail.toLowerCase(Locale.US);
            if (bad && (lowerCase.contains("signature") || lowerCase.contains("different conversation"))) {
                /* A thinking block that no longer verifies: the plain shape would fail the same way. Agent strips thinking and resends. */
                throw e;
            }
            if (fb && !this.noFallback && lowerCase.contains("fallback") && (bad || e.status == 403 || e.status == 404)) {
                this.noFallback = true;
                if (listener != null) {
                    listener.trace("api: server-side fallback rejected (" + clip(e.detail, 160) + "); leaving it out");
                }
                return send(config, str, jSONArray, list, i, listener);
            }
            if (!bad) {
                throw e;
            }
            if (!this.noEffort && (lowerCase.contains("effort") || lowerCase.contains("output_config"))) {
                this.noEffort = true;
                if (listener != null) {
                    listener.trace("api: the effort setting was rejected (" + clip(e.detail, 160) + "); leaving it out");
                }
                return send(config, str, jSONArray, list, i, listener);
            }
            try {
                JSONObject post = post(config, body(config, str, jSONArray, list, i, true, false, false), listener, i, false);
                this.plain = true;
                if (listener != null) {
                    listener.trace("api: the full request shape was rejected (" + clip(e.detail, 160) + "); using the plain shape");
                    return post;
                }
                return post;
            } catch (ApiException e2) {
                throw e;
            }
        }
    }

    public String reach(Config config) {
        HttpURLConnection httpURLConnection = null;
        try {
            httpURLConnection = (HttpURLConnection) endpoint(config.baseUrl).openConnection();
            httpURLConnection.setConnectTimeout(8000);
            httpURLConnection.setReadTimeout(8000);
            httpURLConnection.setRequestMethod("GET");
            httpURLConnection.setRequestProperty("user-agent", AGENT);
            return httpURLConnection.getResponseCode() > 0 ? null : "no answer";
        } catch (ApiException e) {
            return e.getMessage();
        } catch (IOException e2) {
            return String.valueOf(e2);
        } catch (RuntimeException e3) {
            return String.valueOf(e3);
        } finally {
            if (httpURLConnection != null) {
                try {
                    httpURLConnection.disconnect();
                } catch (Exception e4) {
                }
            }
        }
    }

    public String test(Config config) {
        try {
            JSONObject jSONObject = new JSONObject();
            jSONObject.put("model", config.model);
            jSONObject.put("max_tokens", 16);
            jSONObject.put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", "ping")));
            post(config, jSONObject.toString().getBytes("UTF-8"), null, 16, false);
            return null;
        } catch (ApiException e) {
            return e.getMessage();
        } catch (InterruptedException e2) {
            return "أُلغي التحقق.";
        } catch (Exception e3) {
            return "تعذّر التحقق: " + e3.getMessage();
        }
    }

    public String probe(Config config) throws ApiException, InterruptedException {
        boolean z;
        boolean z2 = false;
        ArrayList arrayList = new ArrayList();
        try {
            arrayList.add(new JSONObject().put("role", "user").put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", "Connection test. Call the done tool now with the message: ok"))));
            long currentTimeMillis = System.currentTimeMillis();
            JSONObject send = send(config, Prompts.system(config, 608, 1344), Prompts.tools(), arrayList, Math.max(2048, config.maxTokens), null);
            JSONArray optJSONArray = send.optJSONArray("content");
            if (optJSONArray != null) {
                int i = 0;
                while (true) {
                    z = z2;
                    if (i >= optJSONArray.length()) {
                        break;
                    }
                    JSONObject optJSONObject = optJSONArray.optJSONObject(i);
                    if (optJSONObject != null && "tool_use".equals(optJSONObject.optString("type"))) {
                        z = true;
                    }
                    z2 = z;
                    i++;
                }
            } else {
                z = false;
            }
            JSONObject optJSONObject2 = send.optJSONObject("usage");
            return (System.currentTimeMillis() - currentTimeMillis) + " ms, stop_reason=" + send.optString("stop_reason", "?") + ", tool call=" + (z ? "yes" : "no") + ", output tokens=" + (optJSONObject2 == null ? "?" : String.valueOf(optJSONObject2.optInt("output_tokens"))) + ", request shape=" + mode();
        } catch (JSONException e) {
            throw new ApiException("تعذّر تجهيز الطلب.");
        }
    }
}
