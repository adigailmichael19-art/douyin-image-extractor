package com.douyin.extractor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.pdf.PdfRenderer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Visual PDF page editor: rotate, reorder and delete pages, then save a new PDF. */
public class PdfEditorActivity extends Activity {

    static final String EXTRA_PDF_PATH = "pdf_path";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<Integer, Bitmap> thumbs = new HashMap<>();
    private LinearLayout pagesContainer;
    private TextView titleView;
    private TextView statusView;
    private Button saveButton;
    private PdfPagePlan plan;
    private File sourceFile;
    private volatile File savedFile;
    private volatile boolean saving;
    private volatile boolean destroyed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pdf_editor);
        pagesContainer = findViewById(R.id.pdf_editor_pages);
        titleView = findViewById(R.id.pdf_editor_title);
        statusView = findViewById(R.id.pdf_editor_status);
        saveButton = findViewById(R.id.pdf_editor_save);
        findViewById(R.id.pdf_editor_back).setOnClickListener(v -> finish());
        saveButton.setOnClickListener(v -> save());
        saveButton.setEnabled(false);

        String path = getIntent().getStringExtra(EXTRA_PDF_PATH);
        if (path == null || path.isEmpty()) {
            finish();
            return;
        }
        sourceFile = new File(path);
        titleView.setText(PdfTools.baseName(sourceFile));
        statusView.setText(R.string.pdf_editor_loading);
        loadPages();
    }

    private void loadPages() {
        final File file = sourceFile;
        new Thread(() -> {
            try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(
                    file, ParcelFileDescriptor.MODE_READ_ONLY);
                 PdfRenderer renderer = new PdfRenderer(pfd)) {
                int count = renderer.getPageCount();
                final Map<Integer, Bitmap> loaded = new HashMap<>();
                for (int i = 0; i < count; i++) {
                    PdfRenderer.Page page = renderer.openPage(i);
                    try {
                        int pw = Math.max(1, page.getWidth());
                        int ph = Math.max(1, page.getHeight());
                        float scale = Math.min(240f / Math.max(pw, ph), 2.0f);
                        int bw = Math.max(1, Math.round(pw * scale));
                        int bh = Math.max(1, Math.round(ph * scale));
                        Bitmap bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                        bitmap.eraseColor(android.graphics.Color.WHITE);
                        page.render(bitmap, null, null,
                                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                        loaded.put(i, bitmap);
                    } finally {
                        page.close();
                    }
                }
                ui.post(() -> {
                    if (destroyed || isFinishing()) {
                        recycleThumbs(loaded);
                        return;
                    }
                    thumbs.clear();
                    thumbs.putAll(loaded);
                    plan = new PdfPagePlan(count);
                    saveButton.setEnabled(true);
                    statusView.setText("");
                    rebuildRows();
                });
            } catch (Throwable t) {
                ui.post(() -> {
                    if (!destroyed && !isFinishing()) {
                        String reason = t.getMessage() == null
                                ? t.getClass().getSimpleName() : t.getMessage();
                        statusView.setText(getString(R.string.pdf_editor_loading_error, reason));
                    }
                });
            }
        }, "pdf-editor-load").start();
    }

    private void rebuildRows() {
        if (plan == null) {
            return;
        }
        pagesContainer.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        int total = plan.size();
        for (int pos = 0; pos < total; pos++) {
            final int position = pos;
            final PdfPagePlan.Item item = plan.get(pos);
            View row = inflater.inflate(R.layout.item_pdf_edit_page, pagesContainer, false);
            ImageView thumb = row.findViewById(R.id.page_thumb);
            Bitmap bitmap = thumbs.get(item.pageIndex);
            if (bitmap != null) {
                thumb.setImageBitmap(bitmap);
            }
            TextView label = row.findViewById(R.id.page_label);
            label.setText(getString(R.string.pdf_editor_page_label, pos + 1,
                    PdfPagePlan.rotationLabel(item.rotation)));

            Button left = row.findViewById(R.id.page_rotate_left);
            Button right = row.findViewById(R.id.page_rotate_right);
            Button up = row.findViewById(R.id.page_move_up);
            Button down = row.findViewById(R.id.page_move_down);
            Button delete = row.findViewById(R.id.page_delete);
            left.setOnClickListener(v -> {
                plan.rotate(position, -1);
                rebuildRows();
                statusView.setText(getString(R.string.pdf_editor_page_count, plan.size()));
            });
            right.setOnClickListener(v -> {
                plan.rotate(position, 1);
                rebuildRows();
                statusView.setText(getString(R.string.pdf_editor_page_count, plan.size()));
            });
            up.setEnabled(pos > 0);
            up.setOnClickListener(v -> {
                if (plan.moveUp(position)) {
                    rebuildRows();
                }
            });
            down.setEnabled(pos < total - 1);
            down.setOnClickListener(v -> {
                if (plan.moveDown(position)) {
                    rebuildRows();
                }
            });
            delete.setEnabled(total > 1);
            delete.setOnClickListener(v -> {
                if (plan.size() <= 1) {
                    Toast.makeText(this, R.string.pdf_editor_need_page, Toast.LENGTH_SHORT).show();
                    return;
                }
                plan.remove(position);
                rebuildRows();
                statusView.setText(getString(R.string.pdf_editor_page_count, plan.size()));
            });
            pagesContainer.addView(row);
        }
    }

    private void save() {
        if (plan == null || plan.isEmpty() || saving || sourceFile == null) {
            return;
        }
        saving = true;
        saveButton.setEnabled(false);
        statusView.setText(R.string.pdf_editor_saving);
        final List<PdfPagePlan.Item> snapshot = plan.snapshot();
        final File destination = PdfTools.uniqueFile(sourceFile.getParentFile(),
                PdfTools.baseName(sourceFile) + "_已编辑", ".pdf");
        new Thread(() -> {
            try {
                PdfTools.saveEdited(sourceFile, destination, snapshot, null);
                ui.post(() -> {
                    saving = false;
                    if (destroyed || isFinishing()) {
                        return;
                    }
                    savedFile = destination;
                    saveButton.setEnabled(true);
                    statusView.setText(getString(R.string.pdf_editor_saved,
                            destination.getAbsolutePath()));
                    new AlertDialog.Builder(this)
                            .setTitle(R.string.pdf_editor_title)
                            .setMessage(getString(R.string.pdf_editor_saved,
                                    destination.getAbsolutePath()))
                            .setPositiveButton(android.R.string.ok, (dialog, which) -> finish())
                            .show();
                });
            } catch (Throwable t) {
                ui.post(() -> {
                    saving = false;
                    if (destroyed || isFinishing()) {
                        return;
                    }
                    saveButton.setEnabled(true);
                    String reason = t.getMessage() == null
                            ? t.getClass().getSimpleName() : t.getMessage();
                    statusView.setText(getString(R.string.pdf_editor_save_failed, reason));
                });
            }
        }, "pdf-editor-save").start();
    }

    private static void recycleThumbs(Map<Integer, Bitmap> map) {
        for (Bitmap bitmap : map.values()) {
            if (bitmap != null && !bitmap.isRecycled()) {
                bitmap.recycle();
            }
        }
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        recycleThumbs(thumbs);
        thumbs.clear();
        super.onDestroy();
    }

    PdfPagePlan plan() {
        return plan;
    }

    Button saveButton() {
        return saveButton;
    }

    LinearLayout pagesContainer() {
        return pagesContainer;
    }

    File savedFile() {
        return savedFile;
    }

    boolean isSaving() {
        return saving;
    }

    static Intent intentFor(Activity activity, File pdf) {
        Intent intent = new Intent(activity, PdfEditorActivity.class);
        intent.putExtra(EXTRA_PDF_PATH, pdf.getAbsolutePath());
        return intent;
    }
}
