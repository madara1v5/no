package com.phoneagent.app;

import android.content.Context;
import com.phoneagent.app.core.CustomerStore;
import com.phoneagent.app.core.MemoryCustomerStore;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * CustomerStore kept in the app's files dir as customers.json: {"name": [ {"t": ms, "note": "..."} ]}.
 * Same limits and line format as MemoryCustomerStore: at most 1500 characters of notes per customer
 * and 2000 customers; the least recently updated customer is dropped first.
 * The file is read on first use. A missing or corrupt file starts empty; nothing here throws.
 * Every method is synchronized, so it is safe to call from the worker and the bridge.
 */
final class FileCustomerStore implements CustomerStore {
    private static final String FILE = "customers.json";
    private static final int MAX_NAME = 100;

    private static final class Note {
        final long t;
        final String text;

        Note(long t, String text) {
            this.t = t;
            this.text = text;
        }
    }

    private final File file;
    /** Customer -> notes; the order is the update order, least recently updated first. */
    private LinkedHashMap<String, List<Note>> customers;

    FileCustomerStore(Context context) {
        this.file = new File(context.getApplicationContext().getFilesDir(), FILE);
    }

    @Override
    public synchronized String recall(String customer) {
        String key = key(customer);
        if (key == null) {
            return "";
        }
        load();
        List<Note> notes = customers.get(key);
        return notes == null ? "" : MemoryCustomerStore.trimNotes(lines(notes));
    }

    @Override
    public synchronized void remember(String customer, String note) {
        String key = key(customer);
        if (key == null || note == null || note.trim().length() == 0) {
            return;
        }
        load();
        String text = note.trim();
        if (text.length() > MemoryCustomerStore.MAX_CHARS) {
            // One note never keeps more than the per-customer limit: the file must not grow with a huge note.
            text = text.substring(text.length() - MemoryCustomerStore.MAX_CHARS);
        }
        List<Note> notes = customers.remove(key);
        if (notes == null) {
            notes = new ArrayList<Note>();
        }
        notes.add(new Note(System.currentTimeMillis(), text));
        while (notes.size() > 1 && lines(notes).length() > MemoryCustomerStore.MAX_CHARS) {
            notes.remove(0);
        }
        customers.put(key, notes);
        while (customers.size() > MemoryCustomerStore.MAX_CUSTOMERS) {
            Iterator<String> oldest = customers.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
        save();
    }

    @Override
    public synchronized int count() {
        load();
        return customers.size();
    }

    private static String key(String customer) {
        if (customer == null) {
            return null;
        }
        String name = customer.trim();
        if (name.length() == 0) {
            return null;
        }
        return name.length() > MAX_NAME ? name.substring(0, MAX_NAME) : name;
    }

    /** The notes as "[yyyy-MM-dd HH:mm] text" lines, oldest first, the same text MemoryCustomerStore keeps. */
    private static String lines(List<Note> notes) {
        StringBuilder sb = new StringBuilder();
        for (Note n : notes) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(MemoryCustomerStore.formatLine(n.t, n.text));
        }
        return sb.toString();
    }

    private void load() {
        if (customers != null) {
            return;
        }
        customers = new LinkedHashMap<String, List<Note>>();
        if (!file.isFile()) {
            return;
        }
        try {
            JSONObject all = new JSONObject(read(file));
            final Map<String, List<Note>> found = new HashMap<String, List<Note>>();
            Iterator<String> names = all.keys();
            while (names.hasNext()) {
                String name = names.next();
                JSONArray arr = all.optJSONArray(name);
                if (arr == null) {
                    continue;
                }
                List<Note> notes = new ArrayList<Note>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null && o.optString("note", "").trim().length() > 0) {
                        notes.add(new Note(o.optLong("t", 0L), o.optString("note", "").trim()));
                    }
                }
                String key = key(name);
                if (key != null && notes.size() > 0) {
                    found.put(key, notes);
                }
            }
            List<String> order = new ArrayList<String>(found.keySet());
            Collections.sort(order, new Comparator<String>() {
                @Override
                public int compare(String a, String b) {
                    return Long.compare(lastTime(found.get(a)), lastTime(found.get(b)));
                }
            });
            for (String name : order) {
                customers.put(name, found.get(name));
            }
            while (customers.size() > MemoryCustomerStore.MAX_CUSTOMERS) {
                Iterator<String> oldest = customers.keySet().iterator();
                oldest.next();
                oldest.remove();
            }
        } catch (Exception e) {
            Engine.note("customers file unreadable, starting empty: " + e);
            customers = new LinkedHashMap<String, List<Note>>();
        }
    }

    private static long lastTime(List<Note> notes) {
        long last = 0L;
        for (Note n : notes) {
            last = Math.max(last, n.t);
        }
        return last;
    }

    private void save() {
        try {
            JSONObject all = new JSONObject();
            for (Map.Entry<String, List<Note>> e : customers.entrySet()) {
                JSONArray arr = new JSONArray();
                for (Note n : e.getValue()) {
                    arr.put(new JSONObject().put("t", n.t).put("note", n.text));
                }
                all.put(e.getKey(), arr);
            }
            File tmp = new File(file.getPath() + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                out.write(all.toString().getBytes("UTF-8"));
                out.getFD().sync();
            } finally {
                out.close();
            }
            if (!tmp.renameTo(file)) {
                file.delete();
                if (!tmp.renameTo(file)) {
                    Engine.note("customers file: could not replace the old file");
                }
            }
        } catch (Exception e) {
            Engine.note("customers file not saved: " + e);
        }
    }

    private static String read(File f) throws java.io.IOException {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bytes.write(buf, 0, n);
            }
            return new String(bytes.toByteArray(), "UTF-8");
        } finally {
            in.close();
        }
    }
}
