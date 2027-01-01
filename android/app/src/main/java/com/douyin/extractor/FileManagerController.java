package com.douyin.extractor;

import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ContentUris;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.provider.MediaStore;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Owns the file manager tab: lists the local files the app wrote outside its
 * gallery (generated PDFs and the copies exported to the phone album) and
 * deletes the selected ones straight from local storage.
 *
 * PDFs live in the app's external files directory, so deleting them is a plain
 * File.delete(). Album copies live in public storage: Android 7-9 delete them
 * as files (WRITE_EXTERNAL_STORAGE), Android 10+ deletes them through
 * MediaStore, and when the system does not let the app delete an entry directly
 * it asks the user to confirm with the system dialog (Android 11+).
 */
final class FileManagerController {

    /** One manageable local file: a generated PDF or an album copy. */
    static final class Entry {
        final int type;
        final String name;
        final long size;
        final long lastModified;
        /** Where the file lives, shown to the user: Documents/douyin_pdfs etc. */
        final String location;
        /** PDF entries and album files on Android 7-9. */
        final File file;
        /** Album files on Android 10+ (MediaStore). */
        final Uri uri;
        final String key;

        Entry(int type, String name, long size, long lastModified, String location,
              File file, Uri uri) {
            this.type = type;
            this.name = name;
            this.size = size;
            this.lastModified = lastModified;
            this.location = location;
            this.file = file;
            this.uri = uri;
            this.key = file != null ? file.getAbsolutePath() : String.valueOf(uri);
        }
    }

    private static final String ALBUM = "DouyinExtractor";
    private static final String PDF_LOCATION = "Documents/douyin_pdfs";
    private static final String IMAGE_LOCATION = "Pictures/DouyinExtractor";
    private static final String VIDEO_LOCATION = "Movies/DouyinExtractor";
    private static final String[] ALBUM_PROJECTION = {
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
    };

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
    private final List<Entry> allEntries = new ArrayList<>();
    /** Filtered and sorted view of {@link #allEntries} shown by the adapter. */
    private final List<Entry> entries = new ArrayList<>();
    private final Set<String> selectedKeys = new LinkedHashSet<>();
    private ListQuery.SortMode sortMode = ListQuery.SortMode.DEFAULT;
    private final FileAdapter adapter = new FileAdapter();

    private volatile String lastMessage;
    private volatile boolean busy;
    private AlertDialog dialog;
    private List<Entry> pendingDelete;
    private int pendingConfirmCount;
    private long pendingConfirmBytes;
    private boolean permissionAsked;

    FileManagerController(MainActivity activity, View root) {
        this.activity = activity;
        summary = root.findViewById(R.id.files_summary);
        empty = root.findViewById(R.id.files_empty);
        listView = root.findViewById(R.id.files_list);
        selectAll = root.findViewById(R.id.files_select_all);
        shareButton = root.findViewById(R.id.files_share);
        deleteButton = root.findViewById(R.id.files_delete);
        searchInput = root.findViewById(R.id.files_search);
        sortButton = root.findViewById(R.id.files_sort);
        searchRow = (View) searchInput.getParent();
        sortMode = activity.settings().filesSort();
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
        listView.setOnItemClickListener((parent, view, position, id) -> toggleSelection(position));
        root.findViewById(R.id.files_refresh).setOnClickListener(v -> refresh());
        selectAll.setOnClickListener(v -> {
            if (allSelected()) {
                clearSelection();
            } else {
                selectAllFiles();
            }
        });
        shareButton.setOnClickListener(v -> shareSelected());
        deleteButton.setOnClickListener(v -> deleteSelected());
        updateSelectionUi();
    }

    // ------------------------------------------------------------------
    // Listing
    // ------------------------------------------------------------------

    /** Called every time the file tab becomes visible. */
    void onShown() {
        if (!permissionAsked && !activity.hasAlbumPermissions()) {
            permissionAsked = true;
            activity.requestPermissions(activity.albumPermissions(),
                    MainActivity.REQUEST_FILES_STORAGE);
        }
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
    }

    private void updateSortUi() {
        sortButton.setText(activity.getString(R.string.sort_label, sortMode.label()));
    }

    private void cycleSort() {
        sortMode = sortMode.next();
        activity.settings().setFilesSort(sortMode);
        updateSortUi();
        onQueryChanged();
    }

    /** Test seam: applies a sort mode without cycling the chip. */
    void setSortMode(ListQuery.SortMode mode) {
        sortMode = mode == null ? ListQuery.SortMode.DEFAULT : mode;
        activity.settings().setFilesSort(sortMode);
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

    /** Rebuilds the visible list from all files using the query and sort mode. */
    private void applyQuery() {
        String query = searchInput.getText().toString();
        List<Entry> visible = ListQuery.filter(allEntries, query,
                entry -> entry.name + "\n" + entry.location);
        ListQuery.sort(visible, sortMode,
                entry -> entry.name,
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
        for (File pdf : LocalFileOps.listPdfs(activity.pdfDirectory())) {
            out.add(new Entry(LocalFileOps.TYPE_PDF, pdf.getName(), pdf.length(),
                    pdf.lastModified(), PDF_LOCATION, pdf, null));
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            queryAlbum(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, IMAGE_LOCATION,
                    LocalFileOps.TYPE_IMAGE, out);
            queryAlbum(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, VIDEO_LOCATION,
                    LocalFileOps.TYPE_VIDEO, out);
        } else {
            File pictures = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_PICTURES), ALBUM);
            for (File file : GalleryFileOps.listImages(pictures)) {
                out.add(new Entry(LocalFileOps.TYPE_IMAGE, file.getName(), file.length(),
                        file.lastModified(), IMAGE_LOCATION, file, null));
            }
            File movies = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_MOVIES), ALBUM);
            for (File file : GalleryFileOps.listVideos(movies)) {
                out.add(new Entry(LocalFileOps.TYPE_VIDEO, file.getName(), file.length(),
                        file.lastModified(), VIDEO_LOCATION, file, null));
            }
        }
        Collections.sort(out, (a, b) -> LocalFileOps.compare(a.type, a.lastModified, a.name,
                b.type, b.lastModified, b.name));
        return out;
    }

    private void queryAlbum(Uri collection, String location, int type, List<Entry> out) {
        Cursor cursor = null;
        try {
            cursor = activity.getContentResolver().query(collection, ALBUM_PROJECTION,
                    MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                    new String[]{location + "/%"}, null);
            if (cursor == null) {
                return;
            }
            int idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID);
            int nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME);
            int sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE);
            int dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED);
            while (cursor.moveToNext()) {
                String name = cursor.getString(nameCol);
                if (name == null) {
                    continue;
                }
                long id = cursor.getLong(idCol);
                long size = cursor.getLong(sizeCol);
                long modified = cursor.getLong(dateCol) * 1000L;
                out.add(new Entry(type, name, size, modified, location, null,
                        ContentUris.withAppendedId(collection, id)));
            }
        } catch (RuntimeException ignored) {
            // Provider unavailable: show whatever could be read.
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    private void updateSummary() {
        if (allEntries.isEmpty()) {
            summary.setText(R.string.files_summary_empty);
            activity.onResourceDataChanged();
            return;
        }
        int pdf = 0;
        int images = 0;
        int videos = 0;
        long total = 0;
        for (Entry entry : allEntries) {
            total += entry.size;
            if (entry.type == LocalFileOps.TYPE_PDF) {
                pdf++;
            } else if (entry.type == LocalFileOps.TYPE_IMAGE) {
                images++;
            } else {
                videos++;
            }
        }
        StringBuilder parts = new StringBuilder();
        if (pdf > 0) {
            parts.append(activity.getString(R.string.files_count_pdf, pdf));
        }
        if (images > 0) {
            if (parts.length() > 0) {
                parts.append(" · ");
            }
            parts.append(activity.getString(R.string.files_count_images, images));
        }
        if (videos > 0) {
            if (parts.length() > 0) {
                parts.append(" · ");
            }
            parts.append(activity.getString(R.string.files_count_videos, videos));
        }
        summary.setText(activity.getString(R.string.files_summary_total, parts.toString(),
                LocalFileOps.formatSize(total)));
        activity.onResourceDataChanged();
    }

    private void updateLayout() {
        boolean noMatch = !allEntries.isEmpty() && entries.isEmpty();
        empty.setText(noMatch ? R.string.search_no_result : R.string.files_empty);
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

    void selectAllFiles() {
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
    // Deleting local files
    // ------------------------------------------------------------------

    /** Shares the selected PDFs / images / videos through the in-app share sheet. */
    void shareSelected() {
        final List<Entry> targets = selectedEntries();
        if (targets.isEmpty()) {
            notify(activity.getString(R.string.share_select_first));
            return;
        }
        List<SharePlan.Item> items = new ArrayList<>();
        for (Entry entry : targets) {
            SharePlan.Item item;
            if (entry.file != null) {
                item = SharePlan.Item.fromFile(entry.file);
            } else if (entry.uri != null) {
                item = SharePlan.Item.fromUri(entry.name, entry.size, entry.uri.toString());
            } else {
                item = null;
            }
            if (item != null) {
                items.add(item);
            }
        }
        if (items.isEmpty()) {
            notify(activity.getString(R.string.share_failed));
            return;
        }
        activity.shareSheet().showItems(items);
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
                .setTitle(R.string.files_delete_title)
                .setMessage(activity.getString(R.string.files_delete_message, targets.size(),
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
        if (needsLegacyPermission(targets) && !activity.hasAlbumPermissions()) {
            pendingDelete = targets;
            activity.requestPermissions(activity.albumPermissions(),
                    MainActivity.REQUEST_FILES_STORAGE);
            return;
        }
        runDelete(targets);
    }

    /** Android 7-9 need WRITE_EXTERNAL_STORAGE to delete public album files. */
    private static boolean needsLegacyPermission(List<Entry> targets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return false;
        }
        for (Entry entry : targets) {
            if (entry.type != LocalFileOps.TYPE_PDF) {
                return true;
            }
        }
        return false;
    }

    private void runDelete(final List<Entry> targets) {
        lastMessage = null;
        busy = true;
        updateSelectionUi();
        new Thread(() -> {
            int deleted = 0;
            int failed = 0;
            long freed = 0;
            final List<Uri> confirmUris = new ArrayList<>();
            long confirmTotal = 0;
            for (Entry entry : targets) {
                if (entry.file != null) {
                    if (entry.file.delete()) {
                        deleted++;
                        freed += entry.size;
                    } else {
                        failed++;
                    }
                } else if (entry.uri != null) {
                    try {
                        if (activity.getContentResolver().delete(entry.uri, null, null) > 0) {
                            deleted++;
                            freed += entry.size;
                        } else {
                            failed++;
                        }
                    } catch (SecurityException e) {
                        if (Build.VERSION.SDK_INT >= 30) {
                            confirmUris.add(entry.uri);
                            confirmTotal += entry.size;
                        } else {
                            failed++;
                        }
                    }
                } else {
                    failed++;
                }
            }
            final int fDeleted = deleted;
            final int fFailed = failed;
            final long fFreed = freed;
            final long fConfirmTotal = confirmTotal;
            ui.post(() -> finishDelete(fDeleted, fFailed, fFreed, confirmUris, fConfirmTotal));
        }, "files-delete").start();
    }

    /** Main thread only. */
    private void finishDelete(int deleted, int failed, long freed,
                              List<Uri> confirmUris, long confirmTotal) {
        busy = false;
        if (!confirmUris.isEmpty()) {
            pendingConfirmCount = confirmUris.size();
            pendingConfirmBytes = confirmTotal;
            if (launchSystemDelete(confirmUris)) {
                if (deleted > 0) {
                    String message = activity.getString(R.string.files_deleted_n, deleted,
                            LocalFileOps.formatSize(freed));
                    lastMessage = message;
                    refresh();
                    toast(message);
                } else {
                    refresh();
                }
                return;
            }
            pendingConfirmCount = 0;
            pendingConfirmBytes = 0;
            failed += confirmUris.size();
        }
        String message = failed == 0
                ? activity.getString(R.string.files_deleted_n, deleted,
                        LocalFileOps.formatSize(freed))
                : activity.getString(R.string.files_deleted_partial, deleted, failed,
                        LocalFileOps.formatSize(freed));
        lastMessage = message;
        refresh();
        toast(message);
    }

    /** Android 11+: asks the system to delete entries the app does not own. */
    private boolean launchSystemDelete(List<Uri> uris) {
        if (Build.VERSION.SDK_INT < 30) {
            return false;
        }
        try {
            PendingIntent request = MediaStore.createDeleteRequest(
                    activity.getContentResolver(), uris);
            activity.startIntentSenderForResult(request.getIntentSender(),
                    MainActivity.REQUEST_DELETE_MEDIA, null, 0, 0, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    void onPermissionResult(boolean granted) {
        List<Entry> pending = pendingDelete;
        pendingDelete = null;
        if (pending != null) {
            if (granted) {
                runDelete(pending);
            } else {
                String message = activity.getString(R.string.files_permission_denied);
                lastMessage = message;
                refresh();
                toast(message);
            }
            return;
        }
        refresh();
    }

    /** Result of the system confirm dialog started by {@link #launchSystemDelete}. */
    void onMediaDeleteRequestResult(boolean confirmed) {
        int count = pendingConfirmCount;
        long bytes = pendingConfirmBytes;
        pendingConfirmCount = 0;
        pendingConfirmBytes = 0;
        if (count <= 0) {
            refresh();
            return;
        }
        String message = confirmed
                ? activity.getString(R.string.files_deleted_n, count,
                        LocalFileOps.formatSize(bytes))
                : activity.getString(R.string.files_delete_cancelled);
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
            if (entries.get(i).name.equals(name)) {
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

    private final class FileAdapter extends BaseAdapter {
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
                    : LayoutInflater.from(activity).inflate(R.layout.item_local_file, parent, false);
            Entry entry = entries.get(position);
            TextView badge = view.findViewById(R.id.file_type_badge);
            switch (entry.type) {
                case LocalFileOps.TYPE_PDF:
                    badge.setText(R.string.file_type_pdf);
                    break;
                case LocalFileOps.TYPE_IMAGE:
                    badge.setText(R.string.file_type_image);
                    break;
                default:
                    badge.setText(R.string.file_type_video);
                    break;
            }
            ((TextView) view.findViewById(R.id.file_item_name)).setText(entry.name);
            String time = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                    .format(new Date(entry.lastModified));
            ((TextView) view.findViewById(R.id.file_item_meta)).setText(activity.getString(
                    R.string.file_item_meta, LocalFileOps.formatSize(entry.size), time, entry.location));
            TextView check = view.findViewById(R.id.file_item_check);
            boolean chosen = selectedKeys.contains(entry.key);
            check.setBackgroundResource(chosen
                    ? R.drawable.check_badge_bg : R.drawable.check_ring_bg);
            check.setText(chosen ? "✓" : "");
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