package com.codelinecore.forgesentinel;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Persists recent 32-segment download history locally in SharedPreferences.
 */
final class DownloadHistory {
    static final class Entry {
        final String fileName;
        final String url;
        final String summary;
        final boolean success;
        final long timestampMs;

        Entry(String fileName, String url, String summary, boolean success, long timestampMs) {
            this.fileName = fileName;
            this.url = url;
            this.summary = summary;
            this.success = success;
            this.timestampMs = timestampMs;
        }
    }

    private static final String PREFS = "fs_download_history";
    private static final int MAX_ITEMS = 30;

    private DownloadHistory() {}

    static void add(Context ctx, String fileName, String url, String summary, boolean success) {
        List<Entry> list = list(ctx);
        list.add(0, new Entry(fileName, url, summary, success, System.currentTimeMillis()));
        if (list.size() > MAX_ITEMS) {
            list = list.subList(0, MAX_ITEMS);
        }
        JSONArray arr = new JSONArray();
        for (Entry e : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("name", e.fileName);
                o.put("url", e.url);
                o.put("summary", e.summary);
                o.put("ok", e.success);
                o.put("ts", e.timestampMs);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        prefs(ctx).edit().putString("items", arr.toString()).apply();
    }

    static List<Entry> list(Context ctx) {
        List<Entry> out = new ArrayList<>();
        String raw = prefs(ctx).getString("items", "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new Entry(
                        o.optString("name", "download"),
                        o.optString("url", ""),
                        o.optString("summary", ""),
                        o.optBoolean("ok", true),
                        o.optLong("ts", 0L)
                ));
            }
        } catch (Exception ignored) {}
        return out;
    }

    static void clear(Context ctx) {
        prefs(ctx).edit().clear().apply();
    }

    static String formatTimestamp(long ms) {
        return new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(ms));
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
