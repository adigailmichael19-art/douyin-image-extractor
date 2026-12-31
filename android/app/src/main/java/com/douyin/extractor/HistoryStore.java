package com.douyin.extractor;

import android.content.Context;
import android.content.SharedPreferences;

/** SharedPreferences persistence for {@link ExtractHistory}. */
final class HistoryStore {

    private static final String PREFS = "douyin_extractor_history";
    private static final String KEY_ENTRIES = "entries_json";

    private final SharedPreferences prefs;

    HistoryStore(Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    ExtractHistory load() {
        return ExtractHistory.fromJson(prefs.getString(KEY_ENTRIES, ""));
    }

    void save(ExtractHistory history) {
        prefs.edit().putString(KEY_ENTRIES, history.toJson()).apply();
    }
}
