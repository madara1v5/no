package com.phoneagent.app.core;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public final class Config {
    public static final String DEFAULT_BASE = "https://api.anthropic.com";
    public static final String DEFAULT_MODEL = "claude-sonnet-5-5";
    public final boolean autoReply;
    public final String afterFinish;
    public final String apiKey;
    public final String businessInfo;
    public final int dailyTokenBudget;
    public final boolean disclose;
    public final int intervalMinutes;
    public final int maxRepliesPerHour;
    public final String baseUrl;
    public final Set<String> blockedApps = new HashSet();
    public final String confirmMode;
    public final String effort;
    public final int imageSide;
    public final boolean includeKeyboard;
    public final String instructions;
    public final int jpegQuality;
    public final String keepAlive;
    public final int maxSteps;
    public final int maxTokens;
    public final String model;
    public final boolean remember;
    public final String replyLang;
    public final int settleMs;
    public final String shotMode;
    public final String tapMode;
    public final boolean waitIdle;

    public static JSONObject defaults() {
        JSONObject jSONObject = new JSONObject();
        try {
            jSONObject.put("apiKey", "");
            jSONObject.put("model", DEFAULT_MODEL);
            jSONObject.put("customModel", "");
            jSONObject.put("baseUrl", DEFAULT_BASE);
            jSONObject.put("effort", "medium");
            jSONObject.put("maxTokens", 8192);
            jSONObject.put("maxSteps", 40);
            jSONObject.put("settleMs", 700);
            jSONObject.put("waitIdle", true);
            jSONObject.put("tapMode", "gesture");
            jSONObject.put("shotMode", "auto");
            jSONObject.put("imageSide", 1344);
            jSONObject.put("jpegQuality", 80);
            jSONObject.put("includeKeyboard", false);
            jSONObject.put("includeAllViews", false);
            jSONObject.put("confirmMode", "sensitive");
            jSONObject.put("blockedApps", new JSONArray());
            jSONObject.put("remember", true);
            jSONObject.put("replyLang", "auto");
            jSONObject.put("instructions", "");
            jSONObject.put("theme", "system");
            jSONObject.put("accent", "cobalt");
            jSONObject.put("fontScale", "m");
            jSONObject.put("bubble", true);
            jSONObject.put("pillPos", "top");
            jSONObject.put("keepScreenOn", true);
            jSONObject.put("vibrate", true);
            jSONObject.put("notify", false);
            jSONObject.put("afterFinish", "auto");
            jSONObject.put("keepAlive", "always");
            jSONObject.put("resultSeconds", 8);
            jSONObject.put("voiceLang", "auto");
            jSONObject.put("onboarded", false);
            jSONObject.put("autoReply", false);
            jSONObject.put("disclose", true);
            jSONObject.put("businessInfo", "");
            jSONObject.put("intervalMinutes", 5);
            jSONObject.put("maxRepliesPerHour", 12);
            jSONObject.put("dailyTokenBudget", 400000);
            return jSONObject;
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    public static JSONObject merged(JSONObject jSONObject) {
        JSONObject defaults = defaults();
        if (jSONObject == null) {
            return defaults;
        }
        Iterator<String> keys = jSONObject.keys();
        while (keys.hasNext()) {
            String next = keys.next();
            if (defaults.has(next)) {
                Object opt = defaults.opt(next);
                Object opt2 = jSONObject.opt(next);
                if (opt2 != null && opt2 != JSONObject.NULL) {
                    if (((opt instanceof Boolean) && (opt2 instanceof Boolean)) || ((opt instanceof Number) && (opt2 instanceof Number)) || (((opt instanceof String) && (opt2 instanceof String)) || ((opt instanceof JSONArray) && (opt2 instanceof JSONArray)))) {
                        try {
                            defaults.put(next, opt2);
                        } catch (JSONException e) {
                        }
                    }
                }
            }
        }
        return defaults;
    }

    private static int clamp(int i, int i2, int i3) {
        return Math.max(i2, Math.min(i3, i));
    }

    private static String oneOf(String str, String str2, String... strArr) {
        for (String str3 : strArr) {
            if (str3.equals(str)) {
                return str;
            }
        }
        return str2;
    }

    public Config(JSONObject jSONObject) {
        JSONObject merged = merged(jSONObject);
        this.apiKey = merged.optString("apiKey", "").trim();
        String trim = merged.optString("customModel", "").trim();
        String trim2 = merged.optString("model", DEFAULT_MODEL).trim();
        if (!"custom".equals(trim2)) {
            trim = trim2.length() > 0 ? trim2 : DEFAULT_MODEL;
        } else if (trim.length() <= 0) {
            trim = DEFAULT_MODEL;
        }
        this.model = trim;
        String trim3 = merged.optString("baseUrl", DEFAULT_BASE).trim();
        while (trim3.endsWith("/")) {
            trim3 = trim3.substring(0, trim3.length() - 1);
        }
        /* The client appends /v1/messages itself; a pasted ".../v1" would otherwise give a 404 blamed on the model. */
        if (trim3.toLowerCase(java.util.Locale.US).endsWith("/v1")) {
            trim3 = trim3.substring(0, trim3.length() - 3);
            while (trim3.endsWith("/")) {
                trim3 = trim3.substring(0, trim3.length() - 1);
            }
        }
        this.baseUrl = trim3.length() <= 0 ? DEFAULT_BASE : trim3;
        this.effort = oneOf(merged.optString("effort"), "medium", "low", "medium", "high");
        this.maxTokens = clamp(merged.optInt("maxTokens", 8192), 1024, 16000);
        this.maxSteps = clamp(merged.optInt("maxSteps", 40), 3, 200);
        this.settleMs = clamp(merged.optInt("settleMs", 700), 100, 5000);
        this.waitIdle = merged.optBoolean("waitIdle", true);
        this.tapMode = oneOf(merged.optString("tapMode"), "gesture", "gesture", "click");
        this.shotMode = oneOf(merged.optString("shotMode"), "auto", "auto", "always", "never");
        this.imageSide = clamp(merged.optInt("imageSide", 1344), 480, 2000);
        this.jpegQuality = clamp(merged.optInt("jpegQuality", 80), 30, 95);
        this.includeKeyboard = merged.optBoolean("includeKeyboard", false);
        this.confirmMode = oneOf(merged.optString("confirmMode"), "sensitive", "sensitive", "every", "money");
        this.remember = merged.optBoolean("remember", true);
        this.replyLang = oneOf(merged.optString("replyLang"), "auto", "auto", "ar", "en");
        this.instructions = merged.optString("instructions", "").trim();
        this.afterFinish = oneOf(merged.optString("afterFinish"), "auto", "auto", "chat", "stay");
        this.keepAlive = oneOf(merged.optString("keepAlive"), "always", "always", "tasks", "off");
        this.autoReply = merged.optBoolean("autoReply", false);
        this.disclose = merged.optBoolean("disclose", true);
        this.businessInfo = merged.optString("businessInfo", "").trim();
        this.intervalMinutes = clamp(merged.optInt("intervalMinutes", 5), 2, 60);
        this.maxRepliesPerHour = clamp(merged.optInt("maxRepliesPerHour", 12), 1, 60);
        this.dailyTokenBudget = clamp(merged.optInt("dailyTokenBudget", 400000), 20000, 5000000);
        JSONArray optJSONArray = merged.optJSONArray("blockedApps");
        if (optJSONArray != null) {
            for (int i = 0; i < optJSONArray.length(); i++) {
                String trim4 = optJSONArray.optString(i, "").trim();
                if (trim4.length() > 0) {
                    this.blockedApps.add(trim4);
                }
            }
        }
    }
}
