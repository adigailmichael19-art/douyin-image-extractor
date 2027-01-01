package com.douyin.extractor;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Owns the gallery tab: the list of extracted works and the media grid of the
 * selected work, including multi-select actions.
 *
 * Everything shown here lives in the app's own external files directory; delete
 * never touches anything outside it (not the phone album, not the PDF folder).
 */
final class GalleryController {

    static final class Work {
        final File dir;
        final String title;
        final String author;
        final String awemeId;
        final List<File> images;
        final List<File> videos;
        /** Images first, then videos: the order the grid shows. */
        final List<File> files;
        final long lastModified;

        Work(File dir, String title, String author, String awemeId,
             List<File> images, List<File> videos, long lastModified) {
            this.dir = dir;
            this.title = title;
            this.author = author;
            this.awemeId = awemeId;
            this.images = images;
            this.videos = videos;
            List<File> all = new ArrayList<>(images);
            all.addAll(videos);
            this.files = Collections.unmodifiableList(all);
            this.lastModified = lastModified;
        }
    }

    private static final int THUMB_SIZE = 256;
    private static final int CACHE_BYTES = 6 * 1024 * 1024;
    private static final String ALBUM = "DouyinExtractor";

    private final MainActivity activity;
    private final TextView summary;
    private final TextView empty;
    private final ListView workList;
    private final LinearLayout imagePanel;
    private final GridView imageGrid;
    private final TextView workTitle;
    private final Button selectAll;
    private final LinearLayout actions;
    private final EditText searchInput;
    private final Button sortButton;
    private final View searchRow;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService thumbnails = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(CACHE_BYTES) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    private final List<Work> allWorks = new ArrayList<>();
    /** Filtered and sorted view of {@link #allWorks} shown by the adapter. */
    private final List<Work> works = new ArrayList<>();
    private final List<File> selected = new ArrayList<>();
    private ListQuery.SortMode sortMode = ListQuery.SortMode.DEFAULT;
    private final WorkAdapter workAdapter = new WorkAdapter();
    private final ImageAdapter imageAdapter = new ImageAdapter();

    private volatile Work current;
    private volatile String lastMessage;
    private volatile boolean busy;

    GalleryController(MainActivity activity, View root) {
        this.activity = activity;
        summary = root.findViewById(R.id.gallery_summary);
        empty = root.findViewById(R.id.gallery_empty);
        workList = root.findViewById(R.id.work_list);
        imagePanel = root.findViewById(R.id.image_panel);
        imageGrid = root.findViewById(R.id.image_grid);
        workTitle = root.findViewById(R.id.work_title);
        selectAll = root.findViewById(R.id.gallery_select_all);
        actions = root.findViewById(R.id.gallery_actions);
        searchInput = root.findViewById(R.id.gallery_search);
        sortButton = root.findViewById(R.id.gallery_sort);
        searchRow = (View) searchInput.getParent();
        sortMode = activity.settings().gallerySort();
        updateSortUi();
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                onQueryChanged();
            }
        });
        sortButton.setOnClickListener(v -> cycleSort());

        workList.setAdapter(workAdapter);
        workList.setOnItemClickListener((parent, view, position, id) -> openWork(position));
        imageGrid.setAdapter(imageAdapter);
        // 单击直接进入应用内图片预览（滑动切换 / 双指缩放 / 双击放大 / 分享）；
        // 长按切换多选，保留批量分享、删除与导出 PDF 的原有路径。
        imageGrid.setOnItemClickListener((parent, view, position, id) -> openViewer(position));
        imageGrid.setOnItemLongClickListener((parent, view, position, id) -> {
            toggleSelection(position);
            return true;
        });

        root.findViewById(R.id.gallery_refresh).setOnClickListener(v -> refresh());
        root.findViewById(R.id.gallery_back).setOnClickListener(v -> closeWork());
        selectAll.setOnClickListener(v -> {
            if (allSelected()) {
                clearSelection();
            } else {
                selectAllFiles();
            }
        });
        root.findViewById(R.id.gallery_share).setOnClickListener(v -> shareSelected());
        root.findViewById(R.id.gallery_delete).setOnClickListener(v -> deleteSelected());
        root.findViewById(R.id.gallery_pdf).setOnClickListener(v -> exportSelectedToPdf());
        root.findViewById(R.id.gallery_save).setOnClickListener(v -> saveSelectedToGallery());
        root.findViewById(R.id.gallery_delete_work).setOnClickListener(v -> deleteCurrentWork());
        updateSelectionUi();
    }

    // ------------------------------------------------------------------
    // Works
    // ------------------------------------------------------------------

    void refresh() {
        allWorks.clear();
        File root = activity.galleryRoot();
        File[] children = root.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory()) {
                    // Every folder is listed, including leftovers without media,
                    // so the user can delete them from the gallery.
                    allWorks.add(loadWork(child));
                }
            }
        }
        Collections.sort(allWorks, (a, b) -> Long.compare(b.lastModified, a.lastModified));

        Work open = current;
        if (open != null) {
            Work refreshed = null;
            for (Work work : allWorks) {
                if (work.dir.equals(open.dir)) {
                    refreshed = work;
                    break;
                }
            }
            if (refreshed == null) {
                current = null;
                clearSelection();
            } else {
                current = refreshed;
                synchronized (selected) {
                    selected.retainAll(refreshed.files);
                }
                workTitle.setText(refreshed.title);
            }
        }

        applyQuery();
        updateSummary();
        updateLayout();
        workAdapter.notifyDataSetChanged();
        imageAdapter.notifyDataSetChanged();
        updateSelectionUi();
    }

    private void updateSortUi() {
        sortButton.setText(activity.getString(R.string.sort_label, sortMode.label()));
    }

    private void cycleSort() {
        sortMode = sortMode.next();
        activity.settings().setGallerySort(sortMode);
        updateSortUi();
        onQueryChanged();
    }

    /** Test seam: applies a sort mode without cycling the chip. */
    void setSortMode(ListQuery.SortMode mode) {
        sortMode = mode == null ? ListQuery.SortMode.DEFAULT : mode;
        activity.settings().setGallerySort(sortMode);
        updateSortUi();
        onQueryChanged();
    }

    private void onQueryChanged() {
        applyQuery();
        updateSummary();
        updateLayout();
        workAdapter.notifyDataSetChanged();
    }

    /** Rebuilds the visible list from all works using the query and sort mode. */
    private void applyQuery() {
        String query = searchInput.getText().toString();
        List<Work> visible = ListQuery.filter(allWorks, query,
                work -> work.title + "\n" + work.author + "\n" + work.awemeId
                        + "\n" + work.dir.getName());
        ListQuery.sort(visible, sortMode,
                work -> work.title.isEmpty() ? work.dir.getName() : work.title,
                work -> work.lastModified,
                GalleryController::workSize);
        works.clear();
        works.addAll(visible);
    }

    private static long workSize(Work work) {
        long total = 0L;
        for (File file : work.files) {
            total += file.length();
        }
        return total;
    }

    List<Work> works() {
        return Collections.unmodifiableList(works);
    }

    int workCount() {
        return works.size();
    }

    Work workAt(int position) {
        return position < 0 || position >= works.size() ? null : works.get(position);
    }

    /** 作品列表项的第二行：作者 · 图片数 · 视频数 · 时间（缺项省略）。 */
    static String workMeta(Context context, Work work, String time) {
        StringBuilder meta = new StringBuilder();
        if (!work.author.isEmpty()) {
            meta.append(work.author).append(" · ");
        }
        if (work.images.isEmpty() && work.videos.isEmpty()) {
            meta.append(context.getString(R.string.work_no_media));
        } else {
            if (!work.images.isEmpty()) {
                meta.append(context.getString(R.string.work_images_n, work.images.size()));
            }
            if (!work.videos.isEmpty()) {
                if (!work.images.isEmpty()) {
                    meta.append(" · ");
                }
                meta.append(context.getString(R.string.work_videos_n, work.videos.size()));
            }
        }
        return meta.append(" · ").append(time).toString();
    }

    boolean openWork(int position) {
        if (position < 0 || position >= works.size()) {
            return false;
        }
        current = works.get(position);
        synchronized (selected) {
            selected.clear();
        }
        workTitle.setText(current.title);
        updateLayout();
        imageAdapter.notifyDataSetChanged();
        updateSelectionUi();
        return true;
    }

    void closeWork() {
        current = null;
        clearSelection();
        updateLayout();
        imageAdapter.notifyDataSetChanged();
    }

    boolean isWorkOpen() {
        return current != null;
    }

    Work currentWork() {
        return current;
    }

    int imageCount() {
        Work open = current;
        return open == null ? 0 : open.images.size();
    }

    int videoCount() {
        Work open = current;
        return open == null ? 0 : open.videos.size();
    }

    int fileCount() {
        Work open = current;
        return open == null ? 0 : open.files.size();
    }

    List<File> currentImages() {
        Work open = current;
        return open == null ? Collections.emptyList() : Collections.unmodifiableList(open.images);
    }

    List<File> currentFiles() {
        Work open = current;
        return open == null ? Collections.emptyList() : Collections.unmodifiableList(open.files);
    }

    // ------------------------------------------------------------------
    // Selection
    // ------------------------------------------------------------------

    void toggleSelection(int position) {
        Work open = current;
        if (open == null || position < 0 || position >= open.files.size()) {
            return;
        }
        File file = open.files.get(position);
        synchronized (selected) {
            if (selected.contains(file)) {
                selected.remove(file);
            } else {
                selected.add(file);
            }
        }
        updateSelectionUi();
        imageAdapter.notifyDataSetChanged();
    }

    void selectAllFiles() {
        Work open = current;
        if (open == null) {
            return;
        }
        synchronized (selected) {
            selected.clear();
            selected.addAll(open.files);
        }
        updateSelectionUi();
        imageAdapter.notifyDataSetChanged();
    }

    /** 2.0 的名字：现在选中的是作品里的全部媒体文件（图片与视频）。 */
    void selectAllImages() {
        selectAllFiles();
    }

    int selectedCount() {
        synchronized (selected) {
            return selected.size();
        }
    }

    List<File> selectedFiles() {
        synchronized (selected) {
            return Collections.unmodifiableList(new ArrayList<>(selected));
        }
    }

    /** 已选中的图片：合成 PDF 只用图片。 */
    List<File> selectedImages() {
        List<File> images = new ArrayList<>();
        for (File file : selectedFiles()) {
            if (GalleryFileOps.isImage(file.getName())) {
                images.add(file);
            }
        }
        return images;
    }

    private boolean isSelected(File file) {
        synchronized (selected) {
            return selected.contains(file);
        }
    }

    private boolean allSelected() {
        Work open = current;
        if (open == null || open.files.isEmpty()) {
            return false;
        }
        synchronized (selected) {
            return selected.size() == open.files.size();
        }
    }

    private void clearSelection() {
        synchronized (selected) {
            selected.clear();
        }
        updateSelectionUi();
        imageAdapter.notifyDataSetChanged();
    }

    // ------------------------------------------------------------------
    // Actions
    // ------------------------------------------------------------------

    /** Shares the selected images / videos through the in-app share sheet. */
    void shareSelected() {
        final List<File> targets = selectedFiles();
        if (targets.isEmpty()) {
            notify(activity.getString(R.string.share_select_first));
            return;
        }
        activity.shareSheet().showFiles(targets);
    }

    void deleteSelected() {
        final List<File> targets = selectedFiles();
        if (targets.isEmpty()) {
            notify(activity.getString(R.string.no_files_selected));
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.delete_files_title)
                .setMessage(activity.getString(R.string.delete_files_message, targets.size()))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.delete_selected, (dialog, which) -> deleteConfirmed(targets))
                .show();
    }

    private void deleteConfirmed(final List<File> targets) {
        lastMessage = null;
        new Thread(() -> {
            int deleted = GalleryFileOps.deleteFiles(activity.galleryRoot(), targets);
            String message = activity.getString(R.string.deleted_files_n, deleted);
            synchronized (selected) {
                selected.clear();
            }
            lastMessage = message;
            ui.post(() -> {
                refresh();
                toast(message);
            });
        }, "gallery-delete").start();
    }

    /** 删除列表里的一个作品（整个文件夹，只动应用自己的图库目录）。 */
    void deleteWork(int position) {
        Work work = workAt(position);
        if (work != null) {
            confirmDeleteWork(work);
        }
    }

    /** 删除当前打开的作品（整个文件夹，只动应用自己的图库目录）。 */
    void deleteCurrentWork() {
        Work open = current;
        if (open != null) {
            confirmDeleteWork(open);
        }
    }

    private void confirmDeleteWork(final Work work) {
        new AlertDialog.Builder(activity)
                .setTitle(R.string.delete_work_title)
                .setMessage(activity.getString(R.string.delete_work_message, work.title))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.delete_work_button, (dialog, which) -> deleteWorkConfirmed(work))
                .show();
    }

    private void deleteWorkConfirmed(final Work work) {
        lastMessage = null;
        new Thread(() -> {
            int deleted = GalleryFileOps.deleteTree(activity.galleryRoot(), work.dir);
            String message = deleted > 0
                    ? activity.getString(R.string.deleted_work, work.title)
                    : activity.getString(R.string.delete_work_failed, work.title);
            synchronized (selected) {
                selected.clear();
            }
            lastMessage = message;
            ui.post(() -> {
                refresh();
                toast(message);
            });
        }, "gallery-delete-work").start();
    }

    void exportSelectedToPdf() {
        final List<File> files = selectedImages();
        if (files.isEmpty()) {
            notify(activity.getString(selectedCount() > 0
                    ? R.string.pdf_needs_images : R.string.no_images_selected));
            return;
        }
        lastMessage = null;
        setBusy(true);
        new Thread(() -> {
            String message;
            try {
                File dir = activity.pdfDirectory();
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new IOException("PDF 目录无法创建");
                }
                String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
                        .format(new Date());
                File output = uniqueFile(dir, "图库_" + stamp, ".pdf");
                PdfExporter.exportFiles(activity, files, output, (current, total) -> {
                });
                message = activity.getString(R.string.pdf_done, output.getName());
            } catch (Exception e) {
                String reason = e.getMessage() == null
                        ? e.getClass().getSimpleName() : e.getMessage();
                message = activity.getString(R.string.pdf_failed, reason);
            }
            synchronized (selected) {
                selected.clear();
            }
            lastMessage = message;
            final String done = message;
            ui.post(() -> {
                setBusy(false);
                updateSelectionUi();
                imageAdapter.notifyDataSetChanged();
                toast(done);
            });
        }, "gallery-pdf").start();
    }

    void saveSelectedToGallery() {
        final List<File> files = selectedFiles();
        if (files.isEmpty()) {
            notify(activity.getString(R.string.no_files_selected));
            return;
        }
        final Work open = current;
        lastMessage = null;
        setBusy(true);
        new Thread(() -> {
            int saved = 0;
            for (File file : files) {
                String workId = open == null ? null : open.awemeId;
                if (GalleryExporter.publish(activity, file, ALBUM, workId) != null) {
                    saved++;
                }
            }
            String message = activity.getString(R.string.saved_files_to_album_n, saved);
            lastMessage = message;
            ui.post(() -> {
                setBusy(false);
                toast(message);
            });
        }, "gallery-album").start();
    }

    void openViewer(int position) {
        Work open = current;
        if (open == null || position < 0 || position >= open.files.size()) {
            return;
        }
        File file = open.files.get(position);
        if (GalleryFileOps.isVideo(file.getName())) {
            notify(activity.getString(R.string.video_no_preview));
            return;
        }
        List<String> paths = new ArrayList<>();
        int index = 0;
        for (File image : open.images) {
            if (image.equals(file)) {
                index = paths.size();
            }
            paths.add(image.getAbsolutePath());
        }
        activity.startActivity(ImageViewerActivity.intentFor(activity, paths, index));
    }

    String lastMessage() {
        return lastMessage;
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private Work loadWork(File dir) {
        List<File> images = GalleryFileOps.listImages(dir);
        List<File> videos = GalleryFileOps.listVideos(dir);
        String title = dir.getName();
        String author = "";
        String awemeId = "";
        File info = new File(dir, "info.json");
        if (info.isFile()) {
            try {
                JSONObject json = new JSONObject(readText(info));
                String desc = json.optString("desc", "").trim();
                if (!desc.isEmpty()) {
                    title = desc;
                }
                author = json.optString("author", "").trim();
                awemeId = json.optString("aweme_id", "").trim();
            } catch (Exception ignored) {
                // fall back to the directory name below
            }
        }
        if (awemeId.isEmpty()) {
            String name = dir.getName();
            int underscore = name.lastIndexOf('_');
            if (underscore >= 0 && underscore < name.length() - 1) {
                awemeId = name.substring(underscore + 1);
            }
        }
        return new Work(dir, title, author, awemeId, images, videos, dir.lastModified());
    }

    private static File uniqueFile(File dir, String baseName, String extension) {
        File candidate = new File(dir, baseName + extension);
        int suffix = 2;
        while (candidate.exists()) {
            candidate = new File(dir, baseName + "_" + suffix + extension);
            suffix++;
        }
        return candidate;
    }

    private static String readText(File file) throws IOException {
        InputStream input = new FileInputStream(file);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = input.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            input.close();
        }
    }

    private void updateSummary() {
        int images = 0;
        int videos = 0;
        for (Work work : allWorks) {
            images += work.images.size();
            videos += work.videos.size();
        }
        if (allWorks.isEmpty()) {
            summary.setText(R.string.gallery_summary_empty);
        } else if (videos > 0) {
            summary.setText(activity.getString(R.string.gallery_summary_videos,
                    allWorks.size(), images, videos));
        } else {
            summary.setText(activity.getString(R.string.gallery_summary,
                    allWorks.size(), images));
        }
        activity.onResourceDataChanged();
    }

    private void updateLayout() {
        if (current != null) {
            imagePanel.setVisibility(View.VISIBLE);
            workList.setVisibility(View.GONE);
            empty.setVisibility(View.GONE);
            searchRow.setVisibility(View.GONE);
        } else {
            boolean noMatch = !allWorks.isEmpty() && works.isEmpty();
            imagePanel.setVisibility(View.GONE);
            searchRow.setVisibility(View.VISIBLE);
            workList.setVisibility(works.isEmpty() ? View.GONE : View.VISIBLE);
            empty.setText(noMatch ? R.string.search_no_result : R.string.gallery_empty);
            empty.setVisibility(works.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private void updateSelectionUi() {
        boolean hasSelection = selectedCount() > 0;
        selectAll.setText(allSelected() ? R.string.cancel_select : R.string.select_all);
        for (int i = 0; i < actions.getChildCount(); i++) {
            actions.getChildAt(i).setEnabled(!busy && hasSelection);
        }
    }

    private void setBusy(boolean value) {
        busy = value;
        ui.post(this::updateSelectionUi);
    }

    private void notify(String message) {
        lastMessage = message;
        toast(message);
    }

    private void toast(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
    }

    private void bindThumbnail(final ImageView view, final File file) {
        bindThumbnail(view, file, GalleryFileOps.isVideo(file.getName()));
    }

    private void bindThumbnail(final ImageView view, final File file, final boolean video) {
        final String key = file.getAbsolutePath() + (video ? "#video" : "");
        view.setTag(key);
        Bitmap cached = cache.get(key);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        view.setImageDrawable(null);
        thumbnails.execute(() -> {
            final Bitmap bitmap = video ? decodeVideoThumbnail(file) : decodeThumbnail(file);
            if (bitmap == null) {
                return;
            }
            cache.put(key, bitmap);
            ui.post(() -> {
                if (key.equals(view.getTag())) {
                    view.setImageBitmap(bitmap);
                }
            });
        });
    }

    private static Bitmap decodeThumbnail(File file) {
        String path = file.getAbsolutePath();
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        int largest = Math.max(bounds.outWidth, bounds.outHeight);
        int sample = 1;
        while (largest / sample > THUMB_SIZE) {
            sample *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        return BitmapFactory.decodeFile(path, options);
    }

    /** 视频取首帧做缩略图；取不到时返回 null，界面只留 MP4 角标。 */
    private static Bitmap decodeVideoThumbnail(File file) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(file.getAbsolutePath());
            Bitmap frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (frame == null) {
                return null;
            }
            int largest = Math.max(frame.getWidth(), frame.getHeight());
            if (largest <= THUMB_SIZE) {
                return frame;
            }
            float scale = THUMB_SIZE / (float) largest;
            Bitmap scaled = Bitmap.createScaledBitmap(frame,
                    Math.max(1, Math.round(frame.getWidth() * scale)),
                    Math.max(1, Math.round(frame.getHeight() * scale)), true);
            if (scaled != frame) {
                frame.recycle();
            }
            return scaled;
        } catch (RuntimeException e) {
            return null;
        } finally {
            try {
                retriever.release();
            } catch (IOException | RuntimeException ignored) {
                // nothing left to release
            }
        }
    }

    private final class WorkAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return works.size();
        }

        @Override
        public Work getItem(int position) {
            return works.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView != null ? convertView
                    : LayoutInflater.from(activity).inflate(R.layout.item_work, parent, false);
            Work work = works.get(position);
            ((TextView) view.findViewById(R.id.work_item_title)).setText(work.title);
            String time = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                    .format(new Date(work.lastModified));
            ((TextView) view.findViewById(R.id.work_item_meta)).setText(workMeta(activity, work, time));
            ImageView cover = view.findViewById(R.id.work_cover);
            File coverFile = work.images.isEmpty()
                    ? (work.videos.isEmpty() ? null : work.videos.get(0))
                    : work.images.get(0);
            if (coverFile == null) {
                cover.setImageDrawable(null);
                cover.setTag(null);
            } else {
                bindThumbnail(cover, coverFile);
            }
            view.findViewById(R.id.work_delete).setOnClickListener(v -> deleteWork(position));
            return view;
        }
    }

    private final class ImageAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            Work open = current;
            return open == null ? 0 : open.files.size();
        }

        @Override
        public File getItem(int position) {
            Work open = current;
            return open == null ? null : open.files.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView != null ? convertView
                    : LayoutInflater.from(activity).inflate(R.layout.item_image, parent, false);
            Work open = current;
            if (open == null || position >= open.files.size()) {
                return view;
            }
            File file = open.files.get(position);
            bindThumbnail((ImageView) view.findViewById(R.id.image_thumb), file);
            view.findViewById(R.id.image_badge).setVisibility(
                    GalleryFileOps.isVideo(file.getName()) ? View.VISIBLE : View.GONE);
            boolean chosen = isSelected(file);
            view.findViewById(R.id.image_border)
                    .setVisibility(chosen ? View.VISIBLE : View.GONE);
            view.findViewById(R.id.image_check)
                    .setVisibility(chosen ? View.VISIBLE : View.GONE);
            return view;
        }
    }

    // ------------------------------------------------------------------
    // Accessors for tests
    // ------------------------------------------------------------------

    ListView workListView() {
        return workList;
    }

    GridView imageGridView() {
        return imageGrid;
    }

    LinearLayout actionBar() {
        return actions;
    }

    TextView summaryView() {
        return summary;
    }

    TextView emptyView() {
        return empty;
    }

    LinearLayout imagePanelView() {
        return imagePanel;
    }

    TextView workTitleView() {
        return workTitle;
    }

    Button selectAllButton() {
        return selectAll;
    }

    MainActivity host() {
        return activity;
    }

    EditText searchView() {
        return searchInput;
    }

    Button sortButton() {
        return sortButton;
    }

    ListQuery.SortMode sortMode() {
        return sortMode;
    }

    int totalWorkCount() {
        return allWorks.size();
    }

    /** Number of MP4 files across all downloaded works (same files the video library lists). */
    int totalVideoCount() {
        int count = 0;
        for (Work work : allWorks) {
            count += work.videos.size();
        }
        return count;
    }

    /** Total bytes on disk for every downloaded work directory. */
    long totalBytes() {
        long total = 0;
        for (Work work : allWorks) {
            total += directoryBytes(work.dir);
        }
        return total;
    }

    private static long directoryBytes(File dir) {
        if (dir == null || !dir.exists()) {
            return 0;
        }
        if (dir.isFile()) {
            return dir.length();
        }
        long total = 0;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                total += directoryBytes(child);
            }
        }
        return total;
    }
}
