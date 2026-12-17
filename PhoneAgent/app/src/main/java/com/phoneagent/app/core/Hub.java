package com.phoneagent.app.core;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public final class Hub {
    private static final int MAX_EVENTS = 800;
    private String answer;
    private boolean answered;
    private JSONObject question;
    private int seq;
    private int step;
    private volatile boolean stop;
    private int task;
    private final List<JSONObject> events = new ArrayList();
    private String boot = Long.toHexString(System.nanoTime());
    private String status = "idle";
    private String activity = "";

    public synchronized int newTask() {
        int i;
        i = this.task + 1;
        this.task = i;
        return i;
    }

    public synchronized void emit(String str, String str2) {
        synchronized (this) {
            try {
                JSONObject jSONObject = new JSONObject();
                int i = this.seq + 1;
                this.seq = i;
                this.events.add(jSONObject.put("id", i).put("task", this.task).put("kind", str).put("text", str2 == null ? "" : str2).put("time", System.currentTimeMillis()));
                if (this.events.size() > MAX_EVENTS) {
                    for (int i2 = 0; i2 < 200; i2++) {
                        this.events.remove(0);
                    }
                }
                if ("step".equals(str)) {
                    this.activity = str2;
                }
            } catch (JSONException e) {
            }
        }
    }

    public synchronized JSONArray since(int i) {
        JSONArray jSONArray;
        jSONArray = new JSONArray();
        for (JSONObject jSONObject : this.events) {
            if (jSONObject.optInt("id") > i) {
                jSONArray.put(jSONObject);
            }
        }
        return jSONArray;
    }

    public synchronized int last() {
        return this.seq;
    }

    public synchronized String boot() {
        return this.boot;
    }

    public synchronized String status() {
        return this.status;
    }

    public synchronized int step() {
        return this.step;
    }

    public synchronized String activity() {
        return this.activity;
    }

    public synchronized JSONObject question() {
        return this.question;
    }

    public synchronized void setStatus(String str) {
        this.status = str;
        if ("idle".equals(str)) {
            this.question = null;
            this.activity = "";
        }
        notifyAll();
    }

    public synchronized void progress(int i) {
        this.step = i;
    }

    public synchronized void setActivity(String str) {
        if (str == null) {
            str = "";
        }
        this.activity = str;
    }

    public synchronized void clear() {
        this.events.clear();
        this.boot = Long.toHexString(System.nanoTime());
    }

    public synchronized void requestStop() {
        this.stop = true;
        notifyAll();
    }

    public boolean stopped() {
        return this.stop;
    }

    public synchronized void clearStop() {
        this.stop = false;
    }

    public String ask(String str, String str2, Runnable runnable) throws InterruptedException {
        String str3;
        synchronized (this) {
            this.answer = null;
            this.answered = false;
            try {
                this.question = new JSONObject().put("text", str).put("kind", str2);
            } catch (JSONException e) {
            }
            this.status = "asking";
        }
        emit("ask", str);
        if (runnable != null) {
            try {
                runnable.run();
            } catch (RuntimeException e2) {
            }
        }
        synchronized (this) {
            while (!this.answered && !this.stop) {
                try {
                    wait(500L);
                } catch (Throwable th) {
                    this.question = null;
                    this.status = "working";
                    throw th;
                }
            }
            this.question = null;
            this.status = "working";
            str3 = this.stop ? null : this.answer;
        }
        return str3;
    }

    public boolean answer(String str, String str2) {
        boolean z = true;
        synchronized (this) {
            if (!"asking".equals(this.status) || this.answered) {
                z = false;
            } else {
                this.answer = str;
                this.answered = true;
                notifyAll();
                if (str2 != null && str2.length() > 0) {
                    emit("answer", str2);
                }
            }
        }
        return z;
    }

    public synchronized String dump() {
        String str;
        JSONArray jSONArray = new JSONArray();
        for (int max = Math.max(0, this.events.size() - 400); max < this.events.size(); max++) {
            jSONArray.put(this.events.get(max));
        }
        try {
            str = new JSONObject().put("seq", this.seq).put("task", this.task).put("events", jSONArray).toString();
        } catch (JSONException e) {
            str = "{}";
        }
        return str;
    }

    public synchronized void restore(String str) {
        synchronized (this) {
            try {
                JSONObject jSONObject = new JSONObject(str);
                JSONArray optJSONArray = jSONObject.optJSONArray("events");
                this.events.clear();
                if (optJSONArray != null) {
                    for (int i = 0; i < optJSONArray.length(); i++) {
                        JSONObject optJSONObject = optJSONArray.optJSONObject(i);
                        if (optJSONObject != null) {
                            this.events.add(optJSONObject);
                        }
                    }
                }
                this.seq = Math.max(jSONObject.optInt("seq"), this.events.isEmpty() ? 0 : this.events.get(this.events.size() - 1).optInt("id"));
                this.task = jSONObject.optInt("task");
            } catch (JSONException e) {
            }
        }
    }
}
