package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java record of recent extraction attempts, newest first, capped at
 * {@link #MAX_ENTRIES}. Records are deduplicated by work id (falling back to
 * the link) so re-extracting the same post only refreshes its top entry.
 */
final class ExtractHistory {

    static final int MAX_ENTRIES = 50;

    static final class Record {
        final String link;
        final String awemeId;
        final String title;
        final String author;
        final long timeMillis;
        final boolean ok;
        final String message;
        /** Wall time of the extraction attempt; 0 for records saved by older versions. */
        final long durationMs;

        Record(String link, String awemeId, String title, String author,
               long timeMillis, boolean ok, String message) {
            this(link, awemeId, title, author, timeMillis, ok, message, 0L);
        }

        Record(String link, String awemeId, String title, String author,
               long timeMillis, boolean ok, String message, long durationMs) {
            this.link = link == null ? "" : link;
            this.awemeId = awemeId == null ? "" : awemeId;
            this.title = title == null ? "" : title;
            this.author = author == null ? "" : author;
            this.timeMillis = timeMillis;
            this.ok = ok;
            this.message = message == null ? "" : message;
            this.durationMs = Math.max(0L, durationMs);
        }

        /** Dedupe key: the work id when known, otherwise the link itself. */
        String key() {
            return awemeId.isEmpty() ? "link:" + link : "id:" + awemeId;
        }

        JSONObject toJson() throws JSONException {
            JSONObject json = new JSONObject();
            json.put("link", link);
            json.put("aweme_id", awemeId);
            json.put("title", title);
            json.put("author", author);
            json.put("time", timeMillis);
            json.put("ok", ok);
            json.put("message", message);
            json.put("duration_ms", durationMs);
            return json;
        }

        static Record fromJson(JSONObject json) {
            if (json == null) {
                return null;
            }
            Record record = new Record(
                    json.optString("link", ""),
                    json.optString("aweme_id", ""),
                    json.optString("title", ""),
                    json.optString("author", ""),
                    json.optLong("time", 0L),
                    json.optBoolean("ok", false),
                    json.optString("message", ""),
                    json.optLong("duration_ms", 0L));
            if (record.link.isEmpty() && record.awemeId.isEmpty()) {
                return null;
            }
            return record;
        }
    }

    private final List<Record> records = new ArrayList<>();

    synchronized void add(Record record) {
        if (record == null) {
            return;
        }
        String key = record.key();
        for (int i = records.size() - 1; i >= 0; i--) {
            if (records.get(i).key().equals(key)) {
                records.remove(i);
            }
        }
        records.add(0, record);
        while (records.size() > MAX_ENTRIES) {
            records.remove(records.size() - 1);
        }
    }

    synchronized boolean remove(String key) {
        if (key == null) {
            return false;
        }
        for (int i = records.size() - 1; i >= 0; i--) {
            if (records.get(i).key().equals(key)) {
                records.remove(i);
                return true;
            }
        }
        return false;
    }

    synchronized void clear() {
        records.clear();
    }

    synchronized List<Record> list() {
        return new ArrayList<>(records);
    }

    synchronized int size() {
        return records.size();
    }

    synchronized String toJson() {
        JSONArray array = new JSONArray();
        for (Record record : records) {
            try {
                array.put(record.toJson());
            } catch (JSONException ignored) {
                // A record that cannot be encoded is skipped.
            }
        }
        return array.toString();
    }

    /** Parses persisted history; corrupt or partial JSON yields an empty store. */
    static ExtractHistory fromJson(String json) {
        ExtractHistory history = new ExtractHistory();
        if (json == null || json.trim().isEmpty()) {
            return history;
        }
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                Record record = Record.fromJson(object);
                if (record == null) {
                    continue;
                }
                boolean duplicate = false;
                for (Record existing : history.records) {
                    if (existing.key().equals(record.key())) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate && history.records.size() < MAX_ENTRIES) {
                    history.records.add(record);
                }
            }
        } catch (JSONException | RuntimeException ignored) {
            return new ExtractHistory();
        }
        return history;
    }

    /**
     * Relative time label: 刚刚 / N 分钟前 / N 小时前 / 昨天 HH:mm / MM-dd HH:mm.
     * Uses SimpleDateFormat (java.time needs API 26+, minSdk is 24).
     */
    static String relativeTime(long timeMillis, long nowMillis) {
        long diff = nowMillis - timeMillis;
        if (diff < 0) {
            diff = 0;
        }
        long minute = 60_000L;
        long hour = 60L * minute;
        long day = 24L * hour;
        if (diff < minute) {
            return "刚刚";
        }
        if (diff < hour) {
            return (diff / minute) + " 分钟前";
        }
        if (diff < day) {
            return (diff / hour) + " 小时前";
        }
        if (diff < 2L * day) {
            return "昨天 " + new SimpleDateFormat("HH:mm", Locale.getDefault())
                    .format(new Date(timeMillis));
        }
        return new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                .format(new Date(timeMillis));
    }
}
