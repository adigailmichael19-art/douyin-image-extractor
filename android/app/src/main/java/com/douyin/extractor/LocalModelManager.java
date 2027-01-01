package com.douyin.extractor;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 1.10：本地文字分析大模型的全局状态机（下载 / 导入 / 当前启用模型 / 进度与错误）。
 * 下载和导入在后台线程运行，离开页面后仍继续；进度通过主线程回调给界面。
 */
final class LocalModelManager {
    interface Listener {
        void onModelsChanged();
        void onDownloadProgress();
    }

    static final class DownloadState {
        String specId = "";
        String phase = ""; // prepare/download/verify/import/error
        long downloaded;
        long total;
        long speedBps;
        int sourceIndex;
        String error = "";

        boolean isActive() {
            return !"error".equals(phase) && !"".equals(phase);
        }
    }

    private static LocalModelManager instance;

    private final Context app;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Object lock = new Object();
    private LocalModelDownloader downloader;
    private DownloadState state;

    private LocalModelManager(Context context) {
        app = context.getApplicationContext();
        prefs = app.getSharedPreferences("omni_local_model", Context.MODE_PRIVATE);
    }

    static synchronized LocalModelManager get(Context context) {
        if (instance == null) instance = new LocalModelManager(context);
        return instance;
    }

    File root() {
        return LocalModelStore.rootDir(app);
    }

    boolean isReady(LocalModelCatalog.ModelSpec spec) {
        return spec != null && LocalModelStore.isReady(root(), spec);
    }

    boolean hasImported() {
        return LocalModelStore.hasImported(root());
    }

    String activeId() {
        String id = prefs.getString("active_model", "");
        if (id != null && !id.trim().isEmpty()) return id;
        for (LocalModelCatalog.ModelSpec spec : LocalModelCatalog.all()) {
            if (isReady(spec)) return spec.id;
        }
        if (hasImported()) return LocalModelCatalog.IMPORTED_ID;
        return LocalModelCatalog.RECOMMENDED_ID;
    }

    void setActiveId(String id) {
        prefs.edit().putString("active_model", id == null ? "" : id).apply();
        notifyChanged();
    }

    File activeFile() {
        return LocalModelStore.activeFile(app, activeId());
    }

    String activeTitle() {
        String id = activeId();
        if (LocalModelCatalog.IMPORTED_ID.equals(id)) return "已导入本地模型";
        LocalModelCatalog.ModelSpec spec = LocalModelCatalog.byId(id);
        return spec == null ? "未选择模型" : spec.shortName;
    }

    String statusLine() {
        if (!NativeLlamaRuntime.INSTANCE.isSupported()) {
            return "本地模型：当前设备 ABI 不支持（需 arm64-v8a），已使用离线规则";
        }
        if (activeFile() != null) return "本地模型：已就绪 · " + activeTitle();
        DownloadState s = progress();
        if (s != null && s.isActive()) return "本地模型：正在准备 " + progressLabel(s);
        LocalModelCatalog.ModelSpec rec = LocalModelCatalog.recommended();
        return "本地模型：未下载（推荐 " + rec.shortName + "，" + rec.sizeLabel() + "）";
    }

    static String progressLabel(DownloadState s) {
        if (s == null) return "";
        if ("verify".equals(s.phase)) return "SHA-256 校验中…";
        if ("import".equals(s.phase)) {
            if (s.total > 0) return "导入中 " + percent(s.downloaded, s.total) + "%";
            return "导入中 " + LocalModelStore.humanSize(s.downloaded);
        }
        if ("prepare".equals(s.phase)) return "准备下载…";
        if ("error".equals(s.phase)) return "失败：" + s.error;
        String pct = s.total > 0 ? percent(s.downloaded, s.total) + "%" : "";
        String speed = s.speedBps > 0 ? " · " + LocalModelStore.humanSize(s.speedBps) + "/s" : "";
        return pct + "（" + LocalModelStore.humanSize(s.downloaded)
                + (s.total > 0 ? " / " + LocalModelStore.humanSize(s.total) : "") + "）" + speed;
    }

    private static int percent(long done, long total) {
        if (total <= 0) return 0;
        return (int) Math.max(0, Math.min(100, done * 100L / total));
    }

    DownloadState progress() {
        synchronized (lock) {
            if (state == null) return null;
            DownloadState copy = new DownloadState();
            copy.specId = state.specId;
            copy.phase = state.phase;
            copy.downloaded = state.downloaded;
            copy.total = state.total;
            copy.speedBps = state.speedBps;
            copy.sourceIndex = state.sourceIndex;
            copy.error = state.error;
            return copy;
        }
    }

    void clearError() {
        synchronized (lock) {
            if (state != null && "error".equals(state.phase)) state = null;
        }
        notifyChanged();
    }

    void addListener(Listener listener) {
        if (listener != null) listeners.addIfAbsent(listener);
    }

    void removeListener(Listener listener) {
        if (listener != null) listeners.remove(listener);
    }

    private void notifyChanged() {
        main.post(() -> {
            for (Listener l : listeners) l.onModelsChanged();
        });
    }

    private void notifyProgress() {
        main.post(() -> {
            for (Listener l : listeners) l.onDownloadProgress();
        });
    }

    boolean startDownload(final LocalModelCatalog.ModelSpec spec) {
        if (spec == null) return false;
        final LocalModelDownloader d = new LocalModelDownloader();
        synchronized (lock) {
            if (state != null && state.isActive()) return false;
            if (isReady(spec)) return false;
            final File target = LocalModelStore.modelFile(root(), spec);
            if (target.exists() && target.length() != spec.sizeBytes) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
            }
            downloader = d;
            state = new DownloadState();
            state.specId = spec.id;
            state.phase = "prepare";
            state.total = spec.sizeBytes;
        }
        notifyChanged();
        Thread thread = new Thread(() -> {
            final File part = LocalModelStore.partFile(root(), spec);
            final File target = LocalModelStore.modelFile(root(), spec);
            LocalModelDownloader.Outcome outcome = d.download(spec.urls, part, target, spec.sizeBytes,
                    spec.sha256, new LocalModelDownloader.Listener() {
                        @Override
                        public void onProgress(String phase, long downloaded, long total, long speedBps, int sourceIndex) {
                            synchronized (lock) {
                                if (state == null || !spec.id.equals(state.specId)) return;
                                state.phase = "download".equals(phase) ? "downloading" : phase;
                                state.downloaded = downloaded;
                                state.total = total > 0 ? total : spec.sizeBytes;
                                state.speedBps = speedBps;
                                state.sourceIndex = sourceIndex;
                            }
                            notifyProgress();
                        }
                    });
            synchronized (lock) {
                if (outcome.ok) {
                    state = null;
                    downloader = null;
                    String active = prefs.getString("active_model", "");
                    if (active == null || active.isEmpty() || LocalModelStore.activeFile(app, active) == null) {
                        prefs.edit().putString("active_model", spec.id).apply();
                    }
                } else if (outcome.cancelled) {
                    state = null;
                    downloader = null;
                } else {
                    state.phase = "error";
                    state.error = outcome.error;
                    state.speedBps = 0;
                    downloader = null;
                }
            }
            notifyChanged();
        }, "omni-model-download-" + spec.id);
        thread.setDaemon(true);
        thread.start();
        return true;
    }

    void cancelActiveTask() {
        final LocalModelDownloader d;
        synchronized (lock) {
            d = downloader;
        }
        if (d != null) d.cancel();
    }

    boolean startImport(final Uri uri) {
        if (uri == null) return false;
        synchronized (lock) {
            if (state != null && state.isActive()) return false;
            downloader = null;
            state = new DownloadState();
            state.specId = LocalModelCatalog.IMPORTED_ID;
            state.phase = "prepare";
        }
        notifyChanged();
        Thread thread = new Thread(() -> {
            File root = root();
            File part = LocalModelStore.importedPartFile(root);
            File target = LocalModelStore.importedFile(root);
            File parent = part.getParentFile();
            if (parent != null) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            String error = "";
            long copied = 0;
            long total = -1;
            long lastTime = System.currentTimeMillis();
            long lastBytes = 0;
            try (InputStream in = app.getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(part, false)) {
                if (in == null) throw new java.io.IOException("无法打开所选文件");
                byte[] buffer = new byte[64 * 1024];
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    if (Thread.currentThread().isInterrupted()) throw new java.io.IOException("已取消导入");
                    if (n == 0) continue;
                    out.write(buffer, 0, n);
                    copied += n;
                    long now = System.currentTimeMillis();
                    if (now - lastTime >= 250) {
                        long speed = (copied - lastBytes) * 1000L / Math.max(1L, now - lastTime);
                        updateImportProgress(copied, total, speed);
                        lastBytes = copied;
                        lastTime = now;
                    }
                }
                out.flush();
            } catch (Exception e) {
                error = e.getMessage() == null || e.getMessage().isEmpty() ? e.getClass().getSimpleName() : e.getMessage();
            }
            if (error.isEmpty()) {
                if (copied <= 10L * 1024 * 1024) {
                    error = "模型文件太小（需要完整 GGUF 文件）";
                } else if (!LocalModelStore.hasGgufMagic(part)) {
                    error = "不是有效的 GGUF 模型文件（缺少 GGUF 文件头）";
                }
            }
            boolean ok = false;
            if (error.isEmpty()) {
                if (target.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    target.delete();
                }
                ok = part.renameTo(target);
                if (!ok) error = "无法保存导入的模型";
            }
            synchronized (lock) {
                if (ok) {
                    state = null;
                    prefs.edit().putString("active_model", LocalModelCatalog.IMPORTED_ID).apply();
                } else {
                    //noinspection ResultOfMethodCallIgnored
                    part.delete();
                    state.phase = "error";
                    state.error = error;
                    state.downloaded = copied;
                    state.speedBps = 0;
                }
            }
            notifyChanged();
        }, "omni-model-import");
        thread.setDaemon(true);
        thread.start();
        return true;
    }

    private void updateImportProgress(long copied, long total, long speed) {
        synchronized (lock) {
            if (state == null) return;
            state.phase = "import";
            state.downloaded = copied;
            state.total = total;
            state.speedBps = speed;
        }
        notifyProgress();
    }

    boolean deleteModel(LocalModelCatalog.ModelSpec spec) {
        if (spec == null) return false;
        synchronized (lock) {
            if (state != null && state.isActive() && spec.id.equals(state.specId)) return false;
        }
        LocalModelStore.deleteRecursively(LocalModelStore.modelDir(root(), spec));
        repairActiveAfterDelete(spec.id);
        notifyChanged();
        return true;
    }

    boolean deleteImported() {
        synchronized (lock) {
            if (state != null && state.isActive() && LocalModelCatalog.IMPORTED_ID.equals(state.specId)) return false;
        }
        LocalModelStore.deleteRecursively(new File(root(), LocalModelCatalog.IMPORTED_ID));
        repairActiveAfterDelete(LocalModelCatalog.IMPORTED_ID);
        notifyChanged();
        return true;
    }

    private void repairActiveAfterDelete(String deletedId) {
        if (deletedId == null || !deletedId.equals(activeId())) return;
        String next = "";
        for (LocalModelCatalog.ModelSpec spec : LocalModelCatalog.all()) {
            if (isReady(spec)) { next = spec.id; break; }
        }
        if (next.isEmpty() && hasImported()) next = LocalModelCatalog.IMPORTED_ID;
        prefs.edit().putString("active_model", next).apply();
    }
}
