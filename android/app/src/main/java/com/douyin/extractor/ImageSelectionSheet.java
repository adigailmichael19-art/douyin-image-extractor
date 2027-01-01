package com.douyin.extractor;

import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Bottom sheet shown before saving a multi-image note when the user enabled
 * selective download: every image gets a thumbnail tile with a selection
 * badge, quick all/none/invert actions and a live count.
 */
final class ImageSelectionSheet {

    interface Callback {
        void onConfirm(int[] selectedIndices);

        void onStop();
    }

    private final MainActivity activity;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final LruCache<Integer, Bitmap> thumbs = new LruCache<>(8 * 1024 * 1024) {
        @Override
        protected int sizeOf(Integer key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private final Set<Integer> requested = new HashSet<>();

    private volatile Dialog dialog;
    private volatile boolean showing;
    private Callback callback;
    private ImageSelection selection;
    private List<List<String>> candidates = new ArrayList<>();
    private Extractor extractor;
    private ImageAdapter adapter;
    private TextView subtitle;
    private TextView countView;
    private Button confirmButton;
    private ExecutorService thumbPool;

    ImageSelectionSheet(MainActivity activity) {
        this.activity = activity;
    }

    void show(Extractor extractor, Extractor.Result result, Callback callback) {
        this.extractor = extractor;
        this.callback = callback;
        candidates = result.imageCandidates == null
                ? new ArrayList<>() : new ArrayList<>(result.imageCandidates);
        selection = new ImageSelection(candidates.size());
        requested.clear();
        thumbs.evictAll();
        thumbPool = Executors.newFixedThreadPool(2, r -> {
            Thread thread = new Thread(r, "select-thumb");
            thread.setDaemon(true);
            return thread;
        });

        Dialog sheet = new Dialog(activity, R.style.ShareSheetTheme);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        sheet.setContentView(R.layout.dialog_image_select);
        sheet.setCanceledOnTouchOutside(false);
        sheet.setCancelable(true);

        subtitle = sheet.findViewById(R.id.select_sheet_subtitle);
        countView = sheet.findViewById(R.id.select_count);
        confirmButton = sheet.findViewById(R.id.select_confirm_button);
        GridView grid = sheet.findViewById(R.id.select_grid);
        int total = candidates.size();
        int rows = Math.min(3, Math.max(1, (total + 2) / 3));
        ViewGroup.LayoutParams gridLp = grid.getLayoutParams();
        gridLp.height = dp(rows * 96 + (rows - 1) * 6);
        grid.setLayoutParams(gridLp);
        adapter = new ImageAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> togglePosition(position));

        Button all = sheet.findViewById(R.id.select_all_button);
        Button none = sheet.findViewById(R.id.select_none_button);
        Button invert = sheet.findViewById(R.id.select_invert_button);
        Button stop = sheet.findViewById(R.id.select_stop_button);
        all.setOnClickListener(v -> {
            selection.selectAll();
            refreshSelectionUi();
        });
        none.setOnClickListener(v -> {
            selection.clear();
            refreshSelectionUi();
        });
        invert.setOnClickListener(v -> {
            selection.invert();
            refreshSelectionUi();
        });
        stop.setOnClickListener(v -> stopFromSheet());
        confirmButton.setOnClickListener(v -> confirmFromSheet());
        sheet.setOnCancelListener(d -> stopFromSheet());
        sheet.setOnDismissListener(d -> {
            if (dialog == d) {
                dialog = null;
                cleanup();
            }
        });

        dialog = sheet;
        refreshSelectionUi();
        sheet.show();
        showing = true;
        Window window = sheet.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.BOTTOM);
            WindowManager.LayoutParams params = window.getAttributes();
            params.dimAmount = 0.45f;
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setAttributes(params);
        }
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private void togglePosition(int position) {
        if (selection == null) {
            return;
        }
        selection.toggle(position);
        refreshSelectionUi();
    }

    private void refreshSelectionUi() {
        if (selection == null) {
            return;
        }
        int total = selection.total();
        int chosen = selection.selectedCount();
        subtitle.setText(activity.getString(R.string.select_images_subtitle, total));
        countView.setText(activity.getString(R.string.select_count, chosen, total));
        confirmButton.setText(activity.getString(R.string.select_confirm_n, chosen));
        confirmButton.setEnabled(chosen > 0);
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private void confirmFromSheet() {
        if (selection == null || selection.noneSelected()) {
            Toast.makeText(activity, R.string.select_none_chosen, Toast.LENGTH_SHORT).show();
            return;
        }
        int[] indices = selection.selectedIndices();
        Callback target = callback;
        callback = null;
        dismissDialog();
        if (target != null) {
            target.onConfirm(indices);
        }
    }

    private void stopFromSheet() {
        Callback target = callback;
        callback = null;
        dismissDialog();
        if (target != null) {
            target.onStop();
        }
    }

    private void dismissDialog() {
        showing = false;
        Dialog current = dialog;
        if (current != null) {
            try {
                current.dismiss();
            } catch (RuntimeException ignored) {
                // Already detached from the window.
            }
        }
    }

    private void cleanup() {
        showing = false;
        if (thumbPool != null) {
            thumbPool.shutdownNow();
            thumbPool = null;
        }
        thumbs.evictAll();
        requested.clear();
    }

    /** Dismiss without invoking the callback (stop from outside the sheet). */
    void dismiss() {
        callback = null;
        dismissDialog();
    }

    boolean isShowing() {
        return showing;
    }

    ImageSelection selection() {
        return selection;
    }

    GridView gridView() {
        if (dialog == null) {
            return null;
        }
        return dialog.findViewById(R.id.select_grid);
    }

    Button confirmButton() {
        return confirmButton;
    }

    Button stopButton() {
        if (dialog == null) {
            return null;
        }
        return dialog.findViewById(R.id.select_stop_button);
    }

    TextView countView() {
        return countView;
    }

    TextView subtitleView() {
        return subtitle;
    }

    Dialog dialog() {
        return dialog;
    }

    private final class ImageAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return selection == null ? 0 : selection.total();
        }

        @Override
        public Object getItem(int position) {
            return position;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView != null ? convertView
                    : LayoutInflater.from(activity)
                    .inflate(R.layout.item_select_image, parent, false);
            ViewHolder holder;
            if (view.getTag() instanceof ViewHolder) {
                holder = (ViewHolder) view.getTag();
            } else {
                holder = new ViewHolder(view);
                view.setTag(holder);
            }
            holder.number.setText(String.format(Locale.ROOT, "%02d", position + 1));
            view.setContentDescription(activity.getString(R.string.select_image_desc, position + 1));
            holder.thumb.setContentDescription(
                    activity.getString(R.string.select_image_thumb_desc, position + 1));

            boolean chosen = selection != null && selection.isSelected(position);
            holder.border.setVisibility(chosen ? View.VISIBLE : View.GONE);
            holder.check.setVisibility(chosen ? View.VISIBLE : View.GONE);
            holder.ring.setVisibility(chosen ? View.GONE : View.VISIBLE);

            Bitmap cached = thumbs.get(position);
            if (cached != null) {
                holder.thumb.setImageBitmap(cached);
                holder.placeholder.setVisibility(View.GONE);
            } else {
                holder.thumb.setImageDrawable(null);
                holder.placeholder.setVisibility(View.VISIBLE);
                loadThumbnail(position);
            }
            return view;
        }
    }

    private void loadThumbnail(int position) {
        if (extractor == null || thumbPool == null || position >= candidates.size()
                || !requested.add(position)) {
            return;
        }
        final List<String> urls = candidates.get(position);
        final int target = Math.round(160f * activity.getResources().getDisplayMetrics().density);
        thumbPool.execute(() -> {
            Bitmap bitmap = null;
            try {
                bitmap = extractor.fetchThumbnail(urls, Math.min(target, 320));
            } catch (Throwable ignored) {
                // A failed preview keeps the numbered placeholder tile.
            }
            final Bitmap loaded = bitmap;
            ui.post(() -> {
                Dialog current = dialog;
                if (loaded == null) {
                    return;
                }
                if (current == null || !current.isShowing() || selection == null
                        || position >= selection.total()) {
                    loaded.recycle();
                    return;
                }
                thumbs.put(position, loaded);
                if (adapter != null) {
                    adapter.notifyDataSetChanged();
                }
            });
        });
    }

    private static final class ViewHolder {
        final ImageView thumb;
        final TextView placeholder;
        final View border;
        final TextView number;
        final View ring;
        final TextView check;

        ViewHolder(View root) {
            thumb = root.findViewById(R.id.select_thumb);
            placeholder = root.findViewById(R.id.select_placeholder);
            border = root.findViewById(R.id.select_border);
            number = root.findViewById(R.id.select_number);
            ring = root.findViewById(R.id.select_ring);
            check = root.findViewById(R.id.select_check);
        }
    }
}
