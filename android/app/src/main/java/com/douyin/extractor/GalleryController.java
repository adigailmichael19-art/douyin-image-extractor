package com.douyin.extractor;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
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
 * Owns the gallery tab: the list of extracted works and the image grid of the
 * selected work, including multi-select actions.
 *
 * Everything shown here lives in the app's own external files directory; delete
 * never touches anything outside it.
 */
final class GalleryController {

    static final class Work {
        final File dir;
        final String title;
        final String author;
        final String awemeId;
        final List<File> images;
        final long lastModified;

        Work(File dir, String title, String author, String awemeId,
             List<File> images, long lastModified) {
            this.dir = dir;
            this.title = title;
            this.author = author;
            this.awemeId = awemeId;
            this.images = images;
            this.lastModified = lastModified;
        }
    }

    private static final int THUMB_SIZE = 256;
    private static final int CACHE_BYTES = 6 * 1024 * 1024;
    private static final String ALBUM = "DouyinExtractor";
    private static final String[] META_FILES = {"info.json", "caption.txt"};

    private final MainActivity activity;
    private final TextView summary;
    private final TextView empty;
    private final ListView workList;
    private final LinearLayout imagePanel;
    private final GridView imageGrid;
    private final TextView workTitle;
    private final Button selectAll;
    private final LinearLayout actions;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService thumbnails = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(CACHE_BYTES) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    private final List<Work> works = new ArrayList<>();
    private final List<File> selected = new ArrayList<>();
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

        workList.setAdapter(workAdapter);
        workList.setOnItemClickListener((parent, view, position, id) -> openWork(position));
        imageGrid.setAdapter(imageAdapter);
        imageGrid.setOnItemClickListener((parent, view, position, id) -> toggleSelection(position));
        imageGrid.setOnItemLongClickListener((parent, view, position, id) -> {
            openViewer(position);
            return true;
        });

        root.findViewById(R.id.gallery_refresh).setOnClickListener(v -> refresh());
        root.findViewById(R.id.gallery_back).setOnClickListener(v -> closeWork());
        selectAll.setOnClickListener(v -> {
            if (allSelected()) {
                clearSelection();
            } else {
                selectAllImages();
            }
        });
        root.findViewById(R.id.gallery_delete).setOnClickListener(v -> deleteSelected());
        root.findViewById(R.id.gallery_pdf).setOnClickListener(v -> exportSelectedToPdf());
        root.findViewById(R.id.gallery_save).setOnClickListener(v -> saveSelectedToGallery());
        root.findViewById(R.id.gallery_push).setOnClickListener(v -> pushSelectedToGitHub());
        updateSelectionUi();
    }

    // ------------------------------------------------------------------
    // Works
    // ------------------------------------------------------------------

    void refresh() {
        works.clear();
        File root = activity.galleryRoot();
        File[] children = root.listFiles();
        if (children != null) {
            for (File child : children) {
                if (!child.isDirectory()) {
                    continue;
                }
                Work work = loadWork(child);
                if (work.images.isEmpty() && !new File(child, "info.json").isFile()) {
                    continue;
                }
                works.add(work);
            }
        }
        Collections.sort(works, (a, b) -> Long.compare(b.lastModified, a.lastModified));

        Work open = current;
        if (open != null) {
            Work refreshed = null;
            for (Work work : works) {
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
                    selected.retainAll(refreshed.images);
                }
                workTitle.setText(refreshed.title);
            }
        }

        updateSummary();
        updateLayout();
        workAdapter.notifyDataSetChanged();
        imageAdapter.notifyDataSetChanged();
        updateSelectionUi();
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

    /** 作品列表项的第二行：作者 · 图片数 · 时间（作者为空时省略）。 */
    static String workMeta(Context context, Work work, String time) {
        String meta = context.getString(R.string.work_images_n, work.images.size()) + " · " + time;
        return work.author.isEmpty() ? meta : work.author + " · " + meta;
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

    List<File> currentImages() {
        Work open = current;
        return open == null ? Collections.emptyList() : Collections.unmodifiableList(open.images);
    }

    // ------------------------------------------------------------------
    // Selection
    // ------------------------------------------------------------------

    void toggleSelection(int position) {
        Work open = current;
        if (open == null || position < 0 || position >= open.images.size()) {
            return;
        }
        File file = open.images.get(position);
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

    void selectAllImages() {
        Work open = current;
        if (open == null) {
            return;
        }
        synchronized (selected) {
            selected.clear();
            selected.addAll(open.images);
        }
        updateSelectionUi();
        imageAdapter.notifyDataSetChanged();
    }

    int selectedCount() {
        synchronized (selected) {
            return selected.size();
        }
    }

    List<File> selectedImages() {
        synchronized (selected) {
            return Collections.unmodifiableList(new ArrayList<>(selected));
        }
    }

    private boolean isSelected(File file) {
        synchronized (selected) {
            return selected.contains(file);
        }
    }

    private boolean allSelected() {
        Work open = current;
        if (open == null || open.images.isEmpty()) {
            return false;
        }
        synchronized (selected) {
            return selected.size() == open.images.size();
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

    void deleteSelected() {
        final List<File> targets = selectedImages();
        if (targets.isEmpty()) {
            notify(activity.getString(R.string.no_images_selected));
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.delete_confirm_title)
                .setMessage(activity.getString(R.string.delete_confirm_message, targets.size()))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.delete_selected, (dialog, which) -> deleteConfirmed(targets))
                .show();
    }

    private void deleteConfirmed(final List<File> targets) {
        lastMessage = null;
        new Thread(() -> {
            int deleted = 0;
            for (File file : targets) {
                File parent = file.getParentFile();
                if (parent == null || !isInsideGallery(parent)) {
                    continue;
                }
                if (file.delete()) {
                    deleted++;
                }
            }
            String message = activity.getString(R.string.deleted_n, deleted);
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

    void exportSelectedToPdf() {
        final List<File> files = selectedImages();
        if (files.isEmpty()) {
            notify(activity.getString(R.string.no_images_selected));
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
        final List<File> files = selectedImages();
        if (files.isEmpty()) {
            notify(activity.getString(R.string.no_images_selected));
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
            String message = activity.getString(R.string.saved_to_album_n, saved);
            lastMessage = message;
            ui.post(() -> {
                setBusy(false);
                toast(message);
            });
        }, "gallery-album").start();
    }

    void pushSelectedToGitHub() {
        final List<File> files = new ArrayList<>(selectedImages());
        if (files.isEmpty()) {
            notify(activity.getString(R.string.no_images_selected));
            return;
        }
        final String token = TokenStore.load(activity);
        if (token == null) {
            notify(activity.getString(R.string.push_skipped_token));
            return;
        }
        Work open = current;
        if (open != null) {
            for (String name : META_FILES) {
                File meta = new File(open.dir, name);
                if (meta.isFile() && !files.contains(meta)) {
                    files.add(meta);
                }
            }
        }
        final String awemeId = open == null ? "work" : open.awemeId;
        final String repo = activity.settings().githubRepo();
        final String branch = activity.settings().githubBranch();
        final String prefix = activity.settings().githubPrefix();
        lastMessage = null;
        setBusy(true);
        new Thread(() -> {
            GitHubPublisher.Result result =
                    GitHubPublisher.pushWork(token, repo, branch, prefix, awemeId, files, null);
            String message = result.ok
                    ? activity.getString(R.string.push_done, result.pushedFiles)
                    : activity.getString(R.string.push_failed, result.message);
            if (result.ok) {
                String url = GitHubPublisher.commitUrl(repo, result.commitSha);
                if (url != null) {
                    message = message + "\n" + url;
                }
            }
            lastMessage = message;
            final String shown = message;
            ui.post(() -> {
                setBusy(false);
                toast(shown);
            });
        }, "gallery-push").start();
    }

    void openViewer(int position) {
        Work open = current;
        if (open == null || position < 0 || position >= open.images.size()) {
            return;
        }
        List<String> paths = new ArrayList<>();
        for (File file : open.images) {
            paths.add(file.getAbsolutePath());
        }
        activity.startActivity(ImageViewerActivity.intentFor(activity, paths, position));
    }

    String lastMessage() {
        return lastMessage;
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private Work loadWork(File dir) {
        List<File> images = listImages(dir);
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
        return new Work(dir, title, author, awemeId, images, dir.lastModified());
    }

    private static List<File> listImages(File dir) {
        List<File> images = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files == null) {
            return images;
        }
        for (File file : files) {
            if (file.isFile() && isImage(file.getName())) {
                images.add(file);
            }
        }
        Collections.sort(images, (a, b) -> a.getName().compareTo(b.getName()));
        return images;
    }

    private static boolean isImage(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".png") || lower.endsWith(".webp");
    }

    private boolean isInsideGallery(File dir) {
        try {
            String root = activity.galleryRoot().getCanonicalPath() + File.separator;
            String candidate = dir.getCanonicalPath() + File.separator;
            return candidate.startsWith(root);
        } catch (IOException e) {
            return false;
        }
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
        for (Work work : works) {
            images += work.images.size();
        }
        summary.setText(works.isEmpty()
                ? activity.getString(R.string.gallery_summary_empty)
                : activity.getString(R.string.gallery_summary, works.size(), images));
    }

    private void updateLayout() {
        if (current != null) {
            imagePanel.setVisibility(View.VISIBLE);
            workList.setVisibility(View.GONE);
            empty.setVisibility(View.GONE);
        } else {
            imagePanel.setVisibility(View.GONE);
            workList.setVisibility(works.isEmpty() ? View.GONE : View.VISIBLE);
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
        final String key = file.getAbsolutePath();
        view.setTag(key);
        Bitmap cached = cache.get(key);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        view.setImageDrawable(null);
        thumbnails.execute(() -> {
            final Bitmap bitmap = decodeThumbnail(file);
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
            if (work.images.isEmpty()) {
                cover.setImageDrawable(null);
                cover.setTag(null);
            } else {
                bindThumbnail(cover, work.images.get(0));
            }
            return view;
        }
    }

    private final class ImageAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            Work open = current;
            return open == null ? 0 : open.images.size();
        }

        @Override
        public File getItem(int position) {
            Work open = current;
            return open == null ? null : open.images.get(position);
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
            if (open == null || position >= open.images.size()) {
                return view;
            }
            File file = open.images.get(position);
            bindThumbnail((ImageView) view.findViewById(R.id.image_thumb), file);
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
}
