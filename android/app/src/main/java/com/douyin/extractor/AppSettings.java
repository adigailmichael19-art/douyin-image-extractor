package com.douyin.extractor;

import android.content.Context;
import android.content.SharedPreferences;

/** User preferences. */
final class AppSettings {

    private static final String PREFS = "douyin_extractor_settings";
    private static final String KEY_CLIPBOARD = "clipboard_auto_fill";

    private final SharedPreferences prefs;

    private AppSettings(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    static AppSettings from(Context context) {
        return new AppSettings(context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE));
    }

    boolean clipboardAutoFill() {
        return prefs.getBoolean(KEY_CLIPBOARD, true);
    }

    void setClipboardAutoFill(boolean value) {
        prefs.edit().putBoolean(KEY_CLIPBOARD, value).apply();
    }
}