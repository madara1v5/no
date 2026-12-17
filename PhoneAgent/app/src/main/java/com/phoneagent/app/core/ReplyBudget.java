package com.phoneagent.app.core;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Token budget per UTC day and reply rate limit per hour for the auto-reply mode.
 * Pure Java and deterministic: every method takes the current time in milliseconds.
 * Only the last two days of token totals and the reply times of the last 48 hours are kept.
 */
public final class ReplyBudget {
    private static final long DAY_MS = 86400000L;
    private static final long HOUR_MS = 3600000L;
    private static final long KEEP_MS = 48L * HOUR_MS;

    /** UTC day number -> tokens used that day. */
    private final TreeMap<Long, Long> tokensByDay = new TreeMap<Long, Long>();
    /** Times (ms) of replies sent, oldest first. */
    private final List<Long> replies = new ArrayList<Long>();
    /** Latest time seen; pruning is relative to it so that toJson() needs no clock. */
    private long latest;

    public ReplyBudget() {
    }

    /** Restores a saved state; missing or malformed fields are ignored. */
    public ReplyBudget(JSONObject state) {
        if (state == null) {
            return;
        }
        JSONObject days = state.optJSONObject("tokens");
        if (days != null) {
            Iterator<String> keys = days.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                try {
                    long day = Long.parseLong(k.trim());
                    long tokens = days.optLong(k, 0L);
                    if (day >= 0 && tokens > 0) {
                        tokensByDay.put(day, tokens);
                        latest = Math.max(latest, day * DAY_MS);
                    }
                } catch (NumberFormatException e) {
                    // not a day number: skip it
                }
            }
        }
        JSONArray times = state.optJSONArray("replies");
        if (times != null) {
            for (int i = 0; i < times.length(); i++) {
                long t = times.optLong(i, 0L);
                if (t > 0) {
                    replies.add(t);
                    latest = Math.max(latest, t);
                }
            }
        }
        prune();
    }

    public JSONObject toJson() {
        prune();
        JSONObject out = new JSONObject();
        try {
            JSONObject days = new JSONObject();
            for (java.util.Map.Entry<Long, Long> e : tokensByDay.entrySet()) {
                days.put(String.valueOf(e.getKey()), e.getValue().longValue());
            }
            out.put("tokens", days);
            JSONArray times = new JSONArray();
            for (Long t : replies) {
                times.put(t.longValue());
            }
            out.put("replies", times);
        } catch (JSONException e) {
            // Cannot happen for plain numbers; return what was written.
        }
        return out;
    }

    /** True while the tokens used today (UTC) are below the daily budget. */
    public boolean canStartRun(long now, int dailyTokenBudget) {
        return tokensToday(now) < dailyTokenBudget;
    }

    public void addTokens(long now, int tokens) {
        if (tokens > 0) {
            long day = day(now);
            Long used = tokensByDay.get(day);
            tokensByDay.put(day, (used == null ? 0L : used.longValue()) + tokens);
        }
        touch(now);
    }

    public int tokensToday(long now) {
        Long used = tokensByDay.get(day(now));
        return used == null ? 0 : (int) Math.min(Integer.MAX_VALUE, used.longValue());
    }

    /** True while fewer than maxPerHour replies were sent in the last 60 minutes. */
    public boolean canReply(long now, int maxPerHour) {
        return repliesLastHour(now) < maxPerHour;
    }

    public void recordReply(long now) {
        replies.add(now);
        touch(now);
    }

    public int repliesLastHour(long now) {
        int n = 0;
        for (Long t : replies) {
            if (t.longValue() > now - HOUR_MS) {
                n++;
            }
        }
        return n;
    }

    public int repliesToday(long now) {
        long day = day(now);
        int n = 0;
        for (Long t : replies) {
            if (day(t.longValue()) == day) {
                n++;
            }
        }
        return n;
    }

    private static long day(long ms) {
        return Math.max(0L, ms) / DAY_MS;
    }

    private void touch(long now) {
        latest = Math.max(latest, now);
        prune();
    }

    private void prune() {
        long oldestDay = day(latest) - 1;
        if (oldestDay > 0) {
            tokensByDay.headMap(oldestDay, false).clear();
        }
        long cutoff = latest - KEEP_MS;
        Iterator<Long> it = replies.iterator();
        while (it.hasNext()) {
            if (it.next().longValue() < cutoff) {
                it.remove();
            }
        }
    }
}
