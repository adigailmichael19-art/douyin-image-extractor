package com.douyin.extractor;

import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Owns the 「最近提取」 card on the extract tab: shows the most recent
 * extraction attempts (5 by default, all when expanded) and lets the user fill
 * a link back into the input, delete one record or clear the whole history.
 */
final class HistoryController {

    static final int COLLAPSED_LIMIT = 5;

    private final MainActivity activity;
    private final ExtractHistory history;
    private final HistoryStore store;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final View card;
    private final LinearLayout rows;
    private final Button expandButton;
    private final Button clearButton;

    private boolean expanded;
    private volatile AlertDialog dialog;

    HistoryController(MainActivity activity, ExtractHistory history, HistoryStore store) {
        this.activity = activity;
        this.history = history;
        this.store = store;
        card = activity.findViewById(R.id.history_card);
        rows = activity.findViewById(R.id.history_list);
        expandButton = activity.findViewById(R.id.history_expand);
        clearButton = activity.findViewById(R.id.history_clear);
        expandButton.setOnClickListener(v -> toggleExpanded());
        clearButton.setOnClickListener(v -> confirmClear());
        render();
    }

    /** Adds a finished attempt (worker or main thread) and refreshes the card. */
    void record(String link, String awemeId, String title, String author,
                boolean ok, String message) {
        record(link, awemeId, title, author, ok, message, 0L);
    }

    /** Same as {@link #record(String, String, String, String, boolean, String)} with timing. */
    void record(String link, String awemeId, String title, String author,
                boolean ok, String message, long durationMs) {
        ExtractHistory.Record entry = new ExtractHistory.Record(
                link, awemeId, title, author, System.currentTimeMillis(), ok, message, durationMs);
        history.add(entry);
        store.save(history);
        runOnUi(this::render);
    }

    void delete(String key) {
        if (history.remove(key)) {
            store.save(history);
            runOnUi(this::render);
        }
    }

    void clearAll() {
        history.clear();
        store.save(history);
        runOnUi(this::render);
    }

    void confirmClear() {
        dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.history_clear_title)
                .setMessage(R.string.history_clear_message)
                .setNegativeButton(R.string.files_delete_cancel, null)
                .setPositiveButton(R.string.history_clear_confirm, (d, which) -> clearAll())
                .show();
    }

    void toggleExpanded() {
        expanded = !expanded;
        render();
    }

    private void runOnUi(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run();
        } else {
            ui.post(action);
        }
    }

    /** Main thread only. Rebuilds the visible rows from the in-memory history. */
    void render() {
        List<ExtractHistory.Record> all = history.list();
        if (all.isEmpty()) {
            card.setVisibility(View.GONE);
            rows.removeAllViews();
            return;
        }
        card.setVisibility(View.VISIBLE);
        int limit = expanded ? all.size() : Math.min(COLLAPSED_LIMIT, all.size());
        long now = System.currentTimeMillis();
        rows.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(activity);
        for (int i = 0; i < limit; i++) {
            final ExtractHistory.Record entry = all.get(i);
            View row = inflater.inflate(R.layout.item_history, rows, false);
            TextView titleView = row.findViewById(R.id.history_item_title);
            TextView metaView = row.findViewById(R.id.history_item_meta);
            Button deleteButton = row.findViewById(R.id.history_item_delete);
            titleView.setText(entry.title.isEmpty() ? entry.link : entry.title);
            String time = ExtractHistory.relativeTime(entry.timeMillis, now);
            String status = activity.getString(entry.ok
                    ? R.string.history_status_ok : R.string.history_status_failed);
            if (entry.author.isEmpty()) {
                metaView.setText(activity.getString(R.string.history_meta, time, status));
            } else {
                metaView.setText(activity.getString(R.string.history_meta_author,
                        entry.author, time, status));
            }
            metaView.setTextColor(activity.getColor(entry.ok
                    ? R.color.muted : R.color.danger));
            row.setOnClickListener(v -> activity.fillLinksFromHistory(entry.link));
            deleteButton.setOnClickListener(v -> delete(entry.key()));
            rows.addView(row);
        }
        expandButton.setVisibility(all.size() > COLLAPSED_LIMIT ? View.VISIBLE : View.GONE);
        expandButton.setText(expanded ? R.string.history_collapse : R.string.history_expand_all);
        clearButton.setVisibility(View.VISIBLE);
    }

    // ------------------------------------------------------------------
    // Accessors for tests
    // ------------------------------------------------------------------

    ExtractHistory history() {
        return history;
    }

    View card() {
        return card;
    }

    LinearLayout rows() {
        return rows;
    }

    Button expandButton() {
        return expandButton;
    }

    Button clearButton() {
        return clearButton;
    }

    AlertDialog dialog() {
        return dialog;
    }

    boolean isExpanded() {
        return expanded;
    }
}
