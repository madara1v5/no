package com.phoneagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import com.phoneagent.app.core.Config;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public final class Prefs {
    private static final String FILE = "phone_agent";
    private final List<Listener> listeners = new CopyOnWriteArrayList();
    private final SharedPreferences sp;
    private JSONObject stored;

    public interface Listener {
        void onSettingsChanged();
    }

    Prefs(Context context) {
        this.stored = new JSONObject();
        this.sp = context.getApplicationContext().getSharedPreferences(FILE, 0);
        try {
            this.stored = new JSONObject(this.sp.getString("settings", "{}"));
        } catch (JSONException e) {
            this.stored = new JSONObject();
        }
    }

    public void addListener(Listener listener) {
        this.listeners.add(listener);
    }

    public void removeListener(Listener listener) {
        this.listeners.remove(listener);
    }

    /** Call only while holding {@code this}: the snapshot and the write must not interleave with other edits. */
    private void persistLocked() {
        this.sp.edit().putString("settings", this.stored.toString()).apply();
    }

    private void notifyListeners() {
        Iterator<Listener> it = this.listeners.iterator();
        while (it.hasNext()) {
            try {
                it.next().onSettingsChanged();
            } catch (RuntimeException e) {
                Engine.note("settings listener: " + e);
            }
        }
    }

    public synchronized JSONObject all() {
        return Config.merged(this.stored);
    }

    public synchronized Config config() {
        return new Config(this.stored);
    }

    public synchronized boolean flag(String str) {
        return Config.merged(this.stored).optBoolean(str, false);
    }

    public synchronized String text(String str) {
        return Config.merged(this.stored).optString(str, "");
    }

    public synchronized int number(String str) {
        return Config.merged(this.stored).optInt(str, 0);
    }

    public void setFromJson(String str, String str2) {
        if (str != null && !"apiKey".equals(str)) {
            boolean ok = false;
            synchronized (this) {
                if (Config.defaults().has(str)) {
                    try {
                        this.stored.put(str, new JSONTokener(str2).nextValue());
                        persistLocked();
                        ok = true;
                    } catch (JSONException e) {
                    }
                }
            }
            if (ok) {
                notifyListeners();
            }
        }
    }

    public void setKey(String str) {
        synchronized (this) {
            try {
                this.stored.put("apiKey", str == null ? "" : str.trim());
            } catch (JSONException e) {
            }
            persistLocked();
        }
        notifyListeners();
    }

    public void reset() {
        synchronized (this) {
            JSONObject jSONObject = new JSONObject();
            try {
                jSONObject.put("apiKey", this.stored.optString("apiKey", ""));
                jSONObject.put("onboarded", this.stored.optBoolean("onboarded", false));
            } catch (JSONException e) {
            }
            this.stored = jSONObject;
            persistLocked();
        }
        notifyListeners();
    }

    public String log() {
        return this.sp.getString("log", "");
    }

    public void saveLog(String str) {
        this.sp.edit().putString("log", str).apply();
    }

    public String notes() {
        return this.sp.getString("notes", "");
    }

    public void saveNotes(String str) {
        this.sp.edit().putString("notes", str).apply();
    }

    public long stalled() {
        return this.sp.getLong("stalled", 0L);
    }

    public void setStalled(long j) {
        this.sp.edit().putLong("stalled", j).apply();
    }

    public long running() {
        return this.sp.getLong("running", 0L);
    }

    public void setRunning(long j) {
        this.sp.edit().putLong("running", j).commit();
    }

    public long bgRun() {
        return this.sp.getLong("bgRun", 0L);
    }

    public void setBgRun(long j) {
        this.sp.edit().putLong("bgRun", j).commit();
    }

    public boolean bgOk() {
        return this.sp.getBoolean("bgOk", false);
    }

    public void setBgOk(boolean z) {
        this.sp.edit().putBoolean("bgOk", z).apply();
    }

    /** JSON of ReplyBudget.toJson(); "" when nothing is saved yet. */
    public String replyBudget() {
        return this.sp.getString("replyBudget", "");
    }

    public void saveReplyBudget(String str) {
        this.sp.edit().putString("replyBudget", str).apply();
    }

    /** JSON array of the auto-reply log, newest first; "" when nothing is saved yet. */
    public String replyLog() {
        return this.sp.getString("replyLog", "");
    }

    public void saveReplyLog(String str) {
        this.sp.edit().putString("replyLog", str).apply();
    }

    /** Auto-reply is paused until this time in ms; 0 when it is not paused. */
    public long pausedUntil() {
        return this.sp.getLong("pausedUntil", 0L);
    }

    public void setPausedUntil(long j) {
        this.sp.edit().putLong("pausedUntil", j).apply();
    }

    public String crash() {
        return this.sp.getString("crash", "");
    }

    public void saveCrash(String str) {
        this.sp.edit().putString("crash", str).commit();
    }

    public int bubbleX() {
        return this.sp.getInt("bubbleX", -1);
    }

    public int bubbleY() {
        return this.sp.getInt("bubbleY", -1);
    }

    public void saveBubble(int i, int i2) {
        this.sp.edit().putInt("bubbleX", i).putInt("bubbleY", i2).apply();
    }
}
