package com.phoneagent.app.core;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.function.LongSupplier;

/**
 * In-memory CustomerStore with no Android dependency. Each customer keeps notes as
 * "[yyyy-MM-dd HH:mm] text" lines; only the last MAX_CHARS characters are kept per customer.
 * At most MAX_CUSTOMERS customers are kept; the least recently updated one is dropped first.
 */
public final class MemoryCustomerStore implements CustomerStore {
    public static final int MAX_CHARS = 1500;
    public static final int MAX_CUSTOMERS = 2000;
    private static final int MAX_NAME = 100;

    private final LongSupplier clock;
    /** Insertion order is the update order: remember() moves a customer to the end. */
    private final Map<String, String> notes = new LinkedHashMap<String, String>();

    public MemoryCustomerStore() {
        this(new LongSupplier() {
            @Override
            public long getAsLong() {
                return System.currentTimeMillis();
            }
        });
    }

    /** For tests: the clock gives the time in milliseconds. */
    MemoryCustomerStore(LongSupplier clock) {
        this.clock = clock;
    }

    /** The line stored for a note at the given time: "[yyyy-MM-dd HH:mm] text" (device time zone, newlines removed). */
    public static String formatLine(long nowMs, String note) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        f.setTimeZone(TimeZone.getDefault());
        String text = note == null ? "" : note.replace('\r', ' ').replace('\n', ' ').trim();
        return "[" + f.format(new Date(nowMs)) + "] " + text;
    }

    /** Keeps only the last MAX_CHARS characters of the notes, starting at a line boundary when one exists. */
    public static String trimNotes(String all) {
        if (all.length() <= MAX_CHARS) {
            return all;
        }
        String tail = all.substring(all.length() - MAX_CHARS);
        int nl = tail.indexOf('\n');
        if (nl >= 0 && nl < tail.length() - 1) {
            return tail.substring(nl + 1);
        }
        return tail;
    }

    @Override
    public synchronized String recall(String customer) {
        String key = key(customer);
        if (key == null) {
            return "";
        }
        String all = notes.get(key);
        return all == null ? "" : all;
    }

    @Override
    public synchronized void remember(String customer, String note) {
        String key = key(customer);
        String line = formatLine(clock.getAsLong(), note);
        if (key == null || line.endsWith("] ")) {
            return;
        }
        String previous = notes.remove(key);
        String all = previous == null ? line : previous + "\n" + line;
        notes.put(key, trimNotes(all));
        while (notes.size() > MAX_CUSTOMERS) {
            Iterator<String> oldest = notes.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
    }

    @Override
    public synchronized int count() {
        return notes.size();
    }

    private static String key(String customer) {
        if (customer == null) {
            return null;
        }
        String k = customer.trim();
        if (k.length() == 0) {
            return null;
        }
        return k.length() > MAX_NAME ? k.substring(0, MAX_NAME) : k;
    }
}
