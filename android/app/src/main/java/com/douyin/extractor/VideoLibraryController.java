package com.douyin.extractor;

import android.app.AlertDialog;
import android.graphics.Bitmap;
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
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Owns the 视频库 tab: every MP4 the app downloaded into its own gallery
 * folders, one row per file, with the first frame as thumbnail, the title and
 * author read from info.json, the size, the duration and the save time.
 *
 * Tapping a row plays the video in {@link VideoPlayerActivity}; long-pressing
 * a row (or tapping the ring on its right) selects it. Deleting removes the
 * selected MP4 files straight from the app's gallery root and nothing else:
 * album copies (in 「文件」), images, PDFs and other files stay untouched.
 */
final class VideoLibraryController {

    /** One downloaded MP4 in the library. */
    static final class Entry {
        final File file;
        final File workDir;
        final String title;
        final String author;
        final long size;
        final long lastModified;
        final String key;
        /** Filled in by the background reader; -1 until known or unsupported. */
        volatile long durationMs = -1L;

        Entry(File file, File workDir, String title, String author,
              long size, long lastModified) {
            this.file = file;
            this.workDir = workDir;
            this.title = title;
            this.author = author;
            this.size = size;
            this.lastModified = lastModified;
            this.key = file.getAbsolutePath();
        }
    }

    private static final int THUMB_SIZE = 192;
    private static final int CACHE_BYTES = 4 * 1024 * 1024;

    private final MainActivity activity;
    private final TextView summary;
    private final TextView empty;
    private final ListView listView;
    private final Button selectAll;
    private final Button shareButton;
    private final Button deleteButton;
    private final EditText searchInput;
    private final Button sortButton;
    private final View searchRow;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService workers = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>(CACHE_BYTES) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    private final List<Entry> allEntries = new ArrayList<>();
    /** Filtered and sorted view of {@link #allEntries} shown by the adapter. */
    private final List<Entry> entries = new ArrayList<>();
    private final Set<String> selectedKeys = new LinkedHashSet<>();
    private ListQuery.SortMode sortMode = ListQuery.SortMode.DEFAULT;
    private final VideoAdapter adapter = new VideoAdapter();

    private volatile String lastMessage;
    private volatile boolean busy;
    private AlertDialog dialog;

    VideoLibraryController(MainActivity activity, View root) {
        this.activity = activity;
        summary = root.findViewById(R.id.videos_summary);
        empty = root.findViewById(R.id.videos_empty);
        listView = root.findViewById(R.id.videos_list);
        selectAll = root.findViewById(R.id.videos_select_all);
        shareButton = root.findViewById(R.id.videos_share);
        deleteButton = root.findViewById(R.id.videos_delete);
        searchInput = root.findViewById(R.id.videos_search);
        sortButton = root.findViewById(R.id.videos_sort);
        searchRow = (View) searchInput.getParent();
        sortMode = activity.settings().videosSort();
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

        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> play(position));
        listView.setOnItemLongClickListener((parent, view, position, id) -> {
            toggleSelection(position);
            return true;
        });
        root.findViewById(R.id.videos_refresh).setOnClickListener(v -> refresh());
        selectAll.setOnClickListener(v -> {
            if (allSelected()) {
                clearSelection();
            } else {
                selectAllVideos();
            }
        });
        shareButton.setOnClickListener(v -> shareSelected());
        deleteButton.setOnClickListener(v -> deleteSelected());
        updateSummary();
        updateLayout();
        updateSelectionUi();
    }

    // ------------------------------------------------------------------
    // Listing
    // ------------------------------------------------------------------

    /** Called every time the 视频库 tab becomes visible. */
    void onShown() {
        refresh();
    }

    void refresh() {
        allEntries.clear();
        allEntries.addAll(loadEntries());
        Set<String> alive = new LinkedHashSet<>();
        for (Entry entry : allEntries) {
            alive.add(entry.key);
        }
        selectedKeys.retainAll(alive);
        applyQuery();
        updateSummary();
        updateLayout();
        adapter.notifyDataSetChanged();
        updateSelectionUi();
        loadDurations();
    }

    private void updateSortUi() {
        sortButton.setText(activity.getString(R.string.sort_label, sortMode.label()));
    }

    private void cycleSort() {
        sortMode = sortMode.next();
        activity.settings().setVideosSort(sortMode);
        updateSortUi();
        onQueryChanged();
    }

    /** Test seam: applies a sort mode without cycling the chip. */
    void setSortMode(ListQuery.SortMode mode) {
        sortMode = mode == null ? ListQuery.SortMode.DEFAULT : mode;
        activity.settings().setVideosSort(sortMode);
        updateSortUi();
        onQueryChanged();
    }

    private void onQueryChanged() {
        applyQuery();
        updateSummary();
        updateLayout();
        adapter.notifyDataSetChanged();
        updateSelectionUi();
    }

    /** Rebuilds the visible list from all downloaded videos using query and sort mode. */
    private void applyQuery() {
        String query = searchInput.getText().toString();
        List<Entry> visible = ListQuery.filter(allEntries, query,
                entry -> entry.title + "\n" + entry.author + "\n" + entry.file.getName());
        ListQuery.sort(visible, sortMode,
                entry -> entry.title.isEmpty() ? entry.file.getName() : entry.title,
                entry -> entry.lastModified,
                entry -> entry.size);
        entries.clear();
        entries.addAll(visible);
        Set<String> visibleKeys = new LinkedHashSet<>();
        for (Entry entry : entries) {
            visibleKeys.add(entry.key);
        }
        selectedKeys.retainAll(visibleKeys);
    }

    private List<Entry> loadEntries() {
        List<Entry> out = new ArrayList<>();
        for (File file : VideoLibraryOps.scanDownloaded(activity.galleryRoot())) {
            File workDir = file.getParentFile();
            out.add(new Entry(file, workDir, VideoLibraryOps.workTitle(workDir),
                    VideoLibraryOps.workAuthor(workDir), file.length(), file.lastModified()));
        }
        return out;
    }

    /** Reads the duration of each entry off the UI thread, then repaints. */
    private void loadDurations() {
        for (Entry entry : allEntries) {
            if (entry.durationMs >= 0) {
                continue;
            }
            final Entry target = entry;
            workers.execute(() -> {
                long duration = readDuration(target.file);
                if (duration < 0) {
                    return;
                }
                target.durationMs = duration;
                ui.post(() -> {
                    if (!allEntries.contains(target)) {
                        return;
                    }
                    updateSummary();
                    adapter.notifyDataSetChanged();
                });
            });
        }
    }

    private static long readDuration(File file) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(file.getAbsolutePath());
            String value = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (value == null) {
                return -1L;
            }
            long duration = Long.parseLong(value);
            return duration > 0 ? duration : -1L;
        } catch (RuntimeException e) {
            return -1L;
        } finally {
            try {
                retriever.release();
            } catch (IOException | RuntimeException ignored) {
                // nothing left to release
            }
        }
    }

    private void updateSummary() {
        if (allEntries.isEmpty()) {
            summary.setText(R.string.videos_summary_empty);
            activity.onResourceDataChanged();
            return;
        }
        long totalBytes = 0;
        long totalDuration = 0;
        boolean hasDuration = false;
        for (Entry entry : allEntries) {
            totalBytes += entry.size;
            if (entry.durationMs > 0) {
                totalDuration += entry.durationMs;
                hasDuration = true;
            }
        }
        String size = LocalFileOps.formatSize(totalBytes);
        if (hasDuration) {
            summary.setText(activity.getString(R.string.videos_summary_duration,
                    allEntries.size(), size, VideoLibraryOps.formatDuration(totalDuration)));
        } else {
            summary.setText(activity.getString(R.string.videos_summary, allEntries.size(), size));
        }
        activity.onResourceDataChanged();
    }

    private void updateLayout() {
        boolean noMatch = !allEntries.isEmpty() && entries.isEmpty();
        empty.setText(noMatch ? R.string.search_no_result : R.string.videos_empty);
        boolean isEmpty = entries.isEmpty();
        empty.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        listView.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
    }

    // ------------------------------------------------------------------
    // Selection
    // ------------------------------------------------------------------

    void toggleSelection(int position) {
        if (position < 0 || position >= entries.size()) {
            return;
        }
        String key = entries.get(position).key;
        if (!selectedKeys.remove(key)) {
            selectedKeys.add(key);
        }
        updateSelectionUi();
        adapter.notifyDataSetChanged();
    }

    void selectAllVideos() {
        selectedKeys.clear();
        for (Entry entry : entries) {
            selectedKeys.add(entry.key);
        }
        updateSelectionUi();
        adapter.notifyDataSetChanged();
    }

    void clearSelection() {
        selectedKeys.clear();
        updateSelectionUi();
        adapter.notifyDataSetChanged();
    }

    boolean allSelected() {
        return !entries.isEmpty() && selectedKeys.size() == entries.size();
    }

    int selectedCount() {
        return selectedKeys.size();
    }

    List<Entry> selectedEntries() {
        List<Entry> chosen = new ArrayList<>();
        for (Entry entry : entries) {
            if (selectedKeys.contains(entry.key)) {
                chosen.add(entry);
            }
        }
        return chosen;
    }

    private void updateSelectionUi() {
        selectAll.setText(allSelected() ? R.string.cancel_select : R.string.select_all);
        selectAll.setEnabled(!busy);
        shareButton.setEnabled(!busy && !selectedKeys.isEmpty());
        deleteButton.setEnabled(!busy && !selectedKeys.isEmpty());
    }

    // ------------------------------------------------------------------
    // Playback
    // ------------------------------------------------------------------

    /** Opens the downloaded MP4 in the in-app player. */
    void play(int position) {
        Entry entry = entryAt(position);
        if (entry == null) {
            return;
        }
        if (!entry.file.isFile()) {
            notify(activity.getString(R.string.video_player_missing));
            refresh();
            return;
        }
        try {
            activity.startActivity(VideoPlayerActivity.intentFor(
                    activity, entry.file.getAbsolutePath(), entry.title));
        } catch (RuntimeException e) {
            notify(activity.getString(R.string.video_player_error));
        }
    }

    // ------------------------------------------------------------------
    // Deleting local MP4 files
    // ------------------------------------------------------------------

    /** Shares the selected MP4 files through the in-app share sheet. */
    void shareSelected() {
        final List<Entry> targets = selectedEntries();
        if (targets.isEmpty()) {
            notify(activity.getString(R.string.share_select_first));
            return;
        }
        List<File> files = new ArrayList<>();
        for (Entry entry : targets) {
            files.add(entry.file);
        }
        activity.shareSheet().showFiles(files);
    }

    void deleteSelected() {
        final List<Entry> targets = selectedEntries();
        if (targets.isEmpty()) {
            notify(activity.getString(R.string.no_files_selected));
            return;
        }
        long bytes = 0;
        for (Entry entry : targets) {
            bytes += entry.size;
        }
        dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.videos_delete_title)
                .setMessage(activity.getString(R.string.videos_delete_message, targets.size(),
                        LocalFileOps.formatSize(bytes)))
                .setNegativeButton(R.string.files_delete_cancel, null)
                .setPositiveButton(R.string.files_delete_confirm,
                        (d, which) -> deleteConfirmed(targets))
                .show();
    }

    /** The delete confirmation dialog currently shown (test seam). */
    AlertDialog dialog() {
        return dialog;
    }

    private void deleteConfirmed(final List<Entry> targets) {
        lastMessage = null;
        busy = true;
        updateSelectionUi();
        new Thread(() -> {
            int deleted = 0;
            int failed = 0;
            long freed = 0;
            File root = activity.galleryRoot();
            for (Entry entry : targets) {
                if (entry.file.isFile() && GalleryFileOps.isInside(root, entry.file)
                        && entry.file.delete()) {
                    deleted++;
                    freed += entry.size;
                } else {
                    failed++;
                }
            }
            final int fDeleted = deleted;
            final int fFailed = failed;
            final long fFreed = freed;
            ui.post(() -> finishDelete(fDeleted, fFailed, fFreed));
        }, "videos-delete").start();
    }

    /** Main thread only. */
    private void finishDelete(int deleted, int failed, long freed) {
        busy = false;
        String message = failed == 0
                ? activity.getString(R.string.videos_deleted_n, deleted,
                        LocalFileOps.formatSize(freed))
                : activity.getString(R.string.videos_deleted_partial, deleted, failed,
                        LocalFileOps.formatSize(freed));
        lastMessage = message;
        refresh();
        toast(message);
    }

    // ------------------------------------------------------------------
    // Accessors
    // ------------------------------------------------------------------

    int entryCount() {
        return entries.size();
    }

    Entry entryAt(int position) {
        return position < 0 || position >= entries.size() ? null : entries.get(position);
    }

    List<Entry> entries() {
        return Collections.unmodifiableList(new ArrayList<>(entries));
    }

    int entryIndexByName(String name) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).file.getName().equals(name)) {
                return i;
            }
        }
        return -1;
    }

    String lastMessage() {
        return lastMessage;
    }

    ListView listView() {
        return listView;
    }

    Button selectAllButton() {
        return selectAll;
    }

    Button deleteButton() {
        return deleteButton;
    }

    Button shareButton() {
        return shareButton;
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

    int totalEntryCount() {
        return allEntries.size();
    }

    long totalBytes() {
        long total = 0;
        for (Entry entry : allEntries) {
            total += entry.size;
        }
        return total;
    }

    // ------------------------------------------------------------------
    // Row rendering
    // ------------------------------------------------------------------

    private void bindThumbnail(final ImageView view, final File file) {
        final String key = file.getAbsolutePath();
        view.setTag(key);
        Bitmap cached = thumbs.get(key);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        view.setImageDrawable(null);
        workers.execute(() -> {
            final Bitmap bitmap = decodeThumbnail(file);
            if (bitmap == null) {
                return;
            }
            thumbs.put(key, bitmap);
            ui.post(() -> {
                if (key.equals(view.getTag())) {
                    view.setImageBitmap(bitmap);
                }
            });
        });
    }

    /** First frame of the MP4; null when it cannot be decoded (only the placeholder shows). */
    private static Bitmap decodeThumbnail(File file) {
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

    private final class VideoAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return entries.size();
        }

        @Override
        public Entry getItem(int position) {
            return entries.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView != null ? convertView
                    : LayoutInflater.from(activity).inflate(R.layout.item_library_video, parent, false);
            Entry entry = entries.get(position);
            ((TextView) view.findViewById(R.id.video_item_title)).setText(entry.title);
            String time = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                    .format(new Date(entry.lastModified));
            String duration = entry.durationMs >= 0
                    ? VideoLibraryOps.formatDuration(entry.durationMs)
                    : activity.getString(R.string.video_duration_unknown);
            String size = LocalFileOps.formatSize(entry.size);
            String meta = entry.author.isEmpty()
                    ? activity.getString(R.string.video_item_meta, size, duration, time)
                    : activity.getString(R.string.video_item_meta_author, entry.author,
                            size, duration, time);
            ((TextView) view.findViewById(R.id.video_item_meta)).setText(meta);
            bindThumbnail(view.findViewById(R.id.video_item_thumb), entry.file);
            TextView check = view.findViewById(R.id.video_item_check);
            boolean chosen = selectedKeys.contains(entry.key);
            check.setBackgroundResource(chosen
                    ? R.drawable.check_badge_bg : R.drawable.check_ring_bg);
            check.setText(chosen ? "✓" : "");
            check.setOnClickListener(v -> toggleSelection(position));
            return view;
        }
    }

    // ------------------------------------------------------------------
    // Small helpers
    // ------------------------------------------------------------------

    private void notify(String message) {
        lastMessage = message;
        toast(message);
    }

    private void toast(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
    }
}