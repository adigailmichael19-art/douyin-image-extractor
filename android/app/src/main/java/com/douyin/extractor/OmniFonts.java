package com.douyin.extractor;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * 1.12：全局共享离线字体缓存。启动后后台预加载 Noto Sans SC，切到文档工具/评论区时直接复用，
 * 避免每次新建 Activity 都重新解析 8MB 字体导致首个页面布局抖动。
 */
final class OmniFonts {

    private static final String PATH = "fonts/NotoSansSC-Regular.otf";
    private static final Object LOCK = new Object();
    private static final List<Runnable> WAITERS = new ArrayList<>();
    private static volatile Typeface cached;
    private static boolean loading;

    private OmniFonts() {
    }

    static Typeface cached() {
        return cached;
    }

    static void preload(Context context) {
        load(context, null);
    }

    /** 已缓存时回调立即执行；否则后台加载完成后在主线程回调。 */
    static void load(Context context, Runnable onLoaded) {
        if (cached != null) {
            if (onLoaded != null) onLoaded.run();
            return;
        }
        if (context == null) return;
        final Context app = context.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        boolean start = false;
        synchronized (LOCK) {
            if (cached != null) {
                if (onLoaded != null) main.post(onLoaded);
                return;
            }
            if (onLoaded != null) WAITERS.add(onLoaded);
            if (!loading) {
                loading = true;
                start = true;
            }
        }
        if (!start) return;
        final AssetManager assets = app.getAssets();
        new Thread(() -> {
            Typeface loaded = null;
            try {
                loaded = Typeface.createFromAsset(assets, PATH);
            } catch (Throwable ignored) {
                // 字体不可用时由页面继续使用系统默认字体。
            }
            final Typeface result = loaded;
            if (result != null) cached = result;
            final List<Runnable> waiters;
            synchronized (LOCK) {
                loading = false;
                waiters = new ArrayList<>(WAITERS);
                WAITERS.clear();
            }
            if (result != null && !waiters.isEmpty()) {
                main.post(() -> {
                    for (Runnable waiter : waiters) {
                        try {
                            waiter.run();
                        } catch (Throwable ignored) {
                            // 页面已销毁或无妨。
                        }
                    }
                });
            }
        }, "omni-font-preload").start();
    }
}
