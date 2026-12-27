package com.douyin.extractor;

import android.content.Context;
import android.content.SharedPreferences;

/** User preferences that are not secrets; the GitHub token lives in TokenStore. */
final class AppSettings {

    static final String DEFAULT_REPO = "adigailmichael19-art/douyin-image-extractor";
    static final String DEFAULT_BRANCH = "exports";
    static final String DEFAULT_PREFIX = "exports";

    private static final String PREFS = "douyin_extractor_settings";
    private static final String KEY_CLIPBOARD = "clipboard_auto_fill";
    private static final String KEY_GITHUB_ENABLED = "github_enabled";
    private static final String KEY_GITHUB_REPO = "github_repo";
    private static final String KEY_GITHUB_BRANCH = "github_branch";
    private static final String KEY_GITHUB_PREFIX = "github_prefix";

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

    boolean githubEnabled() {
        return prefs.getBoolean(KEY_GITHUB_ENABLED, false);
    }

    void setGithubEnabled(boolean value) {
        prefs.edit().putBoolean(KEY_GITHUB_ENABLED, value).apply();
    }

    String githubRepo() {
        return prefs.getString(KEY_GITHUB_REPO, DEFAULT_REPO);
    }

    void setGithubRepo(String value) {
        prefs.edit().putString(KEY_GITHUB_REPO, value).apply();
    }

    String githubBranch() {
        return prefs.getString(KEY_GITHUB_BRANCH, DEFAULT_BRANCH);
    }

    void setGithubBranch(String value) {
        prefs.edit().putString(KEY_GITHUB_BRANCH, value).apply();
    }

    String githubPrefix() {
        return prefs.getString(KEY_GITHUB_PREFIX, DEFAULT_PREFIX);
    }

    void setGithubPrefix(String value) {
        prefs.edit().putString(KEY_GITHUB_PREFIX, value).apply();
    }
}
