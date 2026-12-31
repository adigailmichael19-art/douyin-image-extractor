package com.douyin.extractor;

import android.content.Context;
import android.content.SharedPreferences;

/** SharedPreferences persistence for {@link SpeedTuner}. */
final class SpeedStore {

    private static final String PREFS = "douyin_extractor_speed";
    private static final String KEY_STATE = "state_json";

    private final SharedPreferences prefs;

    SpeedStore(Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    SpeedTuner load() {
        return SpeedTuner.fromJson(prefs.getString(KEY_STATE, ""));
    }

    void save(SpeedTuner tuner) {
        if (tuner != null) {
            prefs.edit().putString(KEY_STATE, tuner.toJson()).apply();
        }
    }
}
