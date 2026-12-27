package com.douyin.extractor;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

/**
 * Wires the 「一键清除缓存」 row in Settings: shows how much space the app's
 * cache directories use and empties them on tap.
 *
 * Only the app's cache directories are ever touched (internal cacheDir and
 * externalCacheDir); downloaded works, PDFs, album copies and settings are not
 * cache and stay untouched.
 */
final class CacheController {

    private final MainActivity activity;
    private final TextView sizeView;
    private final Button clearButton;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private volatile long cacheBytes;
    private volatile String lastMessage;
    private volatile boolean busy;
    private volatile boolean clearing;

    CacheController(MainActivity activity, View root) {
        this.activity = activity;
        sizeView = root.findViewById(R.id.cache_size);
        clearButton = root.findViewById(R.id.clear_cache_button);
        clearButton.setOnClickListener(v -> clearNow());
        showSize(0L);
    }

    /** The only two directories the cleaner reads and empties. */
    File[] cacheDirs() {
        return new File[]{activity.getCacheDir(), activity.getExternalCacheDir()};
    }

    /** Called every time the Settings tab becomes visible: recount in the background. */
    void onShown() {
        refresh();
    }

    void refresh() {
        new Thread(() -> {
            long bytes = CacheCleaner.totalBytes(cacheDirs());
            cacheBytes = bytes;
            ui.post(() -> {
                if (!clearing) {
                    showSize(bytes);
                }
            });
        }, "cache-size").start();
    }

    /** Synchronous recount (test seam; avoids racing the background thread). */
    long measureNow() {
        long bytes = CacheCleaner.totalBytes(cacheDirs());
        cacheBytes = bytes;
        showSize(bytes);
        return bytes;
    }

    private void showSize(long bytes) {
        sizeView.setText(activity.getString(R.string.cache_current,
                LocalFileOps.formatSize(bytes)));
    }

    /** One tap: empties the cache directories off the UI thread. */
    void clearNow() {
        if (clearing) {
            return;
        }
        clearing = true;
        busy = true;
        lastMessage = null;
        clearButton.setEnabled(false);
        new Thread(() -> {
            long freed = CacheCleaner.clear(cacheDirs());
            long after = CacheCleaner.totalBytes(cacheDirs());
            String message = freed > 0
                    ? activity.getString(R.string.cache_cleared, LocalFileOps.formatSize(freed))
                    : activity.getString(R.string.cache_cleared_empty);
            lastMessage = message;
            ui.post(() -> {
                clearing = false;
                busy = false;
                cacheBytes = after;
                clearButton.setEnabled(true);
                showSize(after);
                Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
            });
        }, "cache-clear").start();
    }

    // ------------------------------------------------------------------
    // Accessors for tests
    // ------------------------------------------------------------------

    String lastMessage() {
        return lastMessage;
    }

    long cacheBytes() {
        return cacheBytes;
    }

    boolean isBusy() {
        return busy;
    }

    Button button() {
        return clearButton;
    }

    TextView sizeView() {
        return sizeView;
    }
}