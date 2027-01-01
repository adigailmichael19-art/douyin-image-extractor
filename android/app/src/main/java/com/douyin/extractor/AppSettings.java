package com.douyin.extractor;

import android.content.Context;
import android.content.SharedPreferences;

/** User preferences. */
final class AppSettings {

    private static final String PREFS = "douyin_extractor_settings";
    private static final String KEY_CLIPBOARD = "clipboard_auto_fill";
    private static final String KEY_GALLERY_SORT = "gallery_sort_mode";
    private static final String KEY_VIDEOS_SORT = "videos_sort_mode";
    private static final String KEY_FILES_SORT = "files_sort_mode";
    private static final String KEY_SELECTIVE_DOWNLOAD = "selective_download";
    private static final String KEY_DOWNLOAD_MUSIC = "download_music";
    private static final String KEY_CONCURRENCY_CAP = "concurrency_cap";
    private static final String KEY_ACCOUNT_MAX_PAGES = "account_max_pages";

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

    ListQuery.SortMode gallerySort() {
        return ListQuery.SortMode.fromName(prefs.getString(KEY_GALLERY_SORT, ""));
    }

    void setGallerySort(ListQuery.SortMode mode) {
        prefs.edit().putString(KEY_GALLERY_SORT, mode.name()).apply();
    }

    ListQuery.SortMode videosSort() {
        return ListQuery.SortMode.fromName(prefs.getString(KEY_VIDEOS_SORT, ""));
    }

    void setVideosSort(ListQuery.SortMode mode) {
        prefs.edit().putString(KEY_VIDEOS_SORT, mode.name()).apply();
    }

    ListQuery.SortMode filesSort() {
        return ListQuery.SortMode.fromName(prefs.getString(KEY_FILES_SORT, ""));
    }

    void setFilesSort(ListQuery.SortMode mode) {
        prefs.edit().putString(KEY_FILES_SORT, mode.name()).apply();
    }

    boolean selectiveDownload() {
        return prefs.getBoolean(KEY_SELECTIVE_DOWNLOAD, false);
    }

    void setSelectiveDownload(boolean value) {
        prefs.edit().putBoolean(KEY_SELECTIVE_DOWNLOAD, value).apply();
    }

    boolean downloadMusic() {
        return prefs.getBoolean(KEY_DOWNLOAD_MUSIC, true);
    }

    void setDownloadMusic(boolean value) {
        prefs.edit().putBoolean(KEY_DOWNLOAD_MUSIC, value).apply();
    }

    int concurrencyCap() {
        int value = prefs.getInt(KEY_CONCURRENCY_CAP, 4);
        return value == 2 || value == 4 || value == 6 ? value : 4;
    }

    int nextConcurrencyCap() {
        int current = concurrencyCap();
        return current == 2 ? 4 : (current == 4 ? 6 : 2);
    }

    void setConcurrencyCap(int value) {
        prefs.edit().putInt(KEY_CONCURRENCY_CAP,
                value == 2 || value == 4 || value == 6 ? value : 4).apply();
    }

    int accountMaxPages() {
        int value = prefs.getInt(KEY_ACCOUNT_MAX_PAGES, 3);
        return Math.max(1, Math.min(10, value));
    }

    void setAccountMaxPages(int value) {
        prefs.edit().putInt(KEY_ACCOUNT_MAX_PAGES, Math.max(1, Math.min(10, value))).apply();
    }
}