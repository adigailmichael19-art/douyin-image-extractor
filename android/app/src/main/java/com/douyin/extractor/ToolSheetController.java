package com.douyin.extractor;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Bottom glass tool dock and its document-tools sheet. All common document
 * operations live in this one functional area at the bottom of the screen.
 */
final class ToolSheetController {

    interface FileCallback {
        void onFile(File file);
    }

    private interface Task {
        String run() throws Exception;
    }

    private final MainActivity activity;
    private final View scrim;
    private final View sheet;
    private final View toolButton;
    private final View header;
    private final LinearLayout grid;
    private final BlurBackdropView dockBlur;
    private final BlurBackdropView sheetBlur;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<View> toolItems = new ArrayList<>();

    private boolean open;

    ToolSheetController(MainActivity activity, View root) {
        this.activity = activity;
        scrim = root.findViewById(R.id.tool_scrim);
        sheet = root.findViewById(R.id.tool_sheet);
        toolButton = root.findViewById(R.id.tool_dock_button);
        header = root.findViewById(R.id.tool_header);
        grid = root.findViewById(R.id.tool_grid);
        dockBlur = root.findViewById(R.id.dock_blur);
        sheetBlur = root.findViewById(R.id.tool_sheet_blur);

        View content = root.findViewById(R.id.content_root);
        dockBlur.setBlurRadiusDp(18f);
        dockBlur.setDownscale(4f);
        dockBlur.attachTo(content);
        sheetBlur.setBlurRadiusDp(26f);
        sheetBlur.setDownscale(5f);
        sheetBlur.attachTo(content);

        buildTools();
        toolButton.setOnClickListener(v -> openSheet());
        scrim.setOnClickListener(v -> closeSheet(true));
        root.findViewById(R.id.tool_sheet_close).setOnClickListener(v -> closeSheet(true));
    }

    private int dp(float value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private void buildTools() {
        ToolCatalog.Spec[] all = ToolCatalog.ALL;
        for (int start = 0; start < all.length; start += 2) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false);
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            for (int column = 0; column < 2 && start + column < all.length; column++) {
                ToolCatalog.Spec spec = all[start + column];
                View item = LayoutInflater.from(activity)
                        .inflate(R.layout.item_tool, row, false);
                ((TextView) item.findViewById(R.id.tool_glyph)).setText(spec.glyph);
                ((TextView) item.findViewById(R.id.tool_title))
                        .setText(spec.titleRes);
                ((TextView) item.findViewById(R.id.tool_subtitle))
                        .setText(spec.subtitleRes);
                String description = activity.getString(spec.titleRes) + "，"
                        + activity.getString(spec.subtitleRes);
                item.setContentDescription(description);
                final int toolId = spec.id;
                item.setOnClickListener(v -> onToolSelected(toolId));
                row.addView(item);
                toolItems.add(item);
            }
            if (start + 1 >= all.length) {
                View spacer = new View(activity);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, 1, 1f);
                lp.setMargins(dp(4), dp(4), dp(4), dp(4));
                spacer.setLayoutParams(lp);
                row.addView(spacer);
            }
            grid.addView(row);
        }
    }

    boolean isOpen() {
        return open;
    }

    void openSheet() {
        if (open) {
            return;
        }
        open = true;
        cancelSheetAnimators();
        scrim.setVisibility(View.VISIBLE);
        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(220L)
                .setInterpolator(new DecelerateInterpolator()).start();

        sheet.setVisibility(View.VISIBLE);
        sheet.setTranslationY(dp(470));
        sheet.setAlpha(0.55f);
        sheet.setScaleX(0.97f);
        sheet.setScaleY(0.97f);
        sheet.animate().translationY(0f).alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(390L)
                .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                .start();
        toolButton.setActivated(true);

        // DSHgo-style right-to-left fade lockup for the header, then staggered tiles.
        header.setAlpha(0f);
        header.setTranslationX(dp(26));
        header.animate().alpha(1f).translationX(0f).setStartDelay(60L)
                .setDuration(320L)
                .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f)).start();
        for (int i = 0; i < toolItems.size(); i++) {
            View item = toolItems.get(i);
            item.animate().cancel();
            item.setAlpha(0f);
            item.setTranslationY(dp(16));
            item.setScaleX(0.96f);
            item.setScaleY(0.96f);
            item.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setStartDelay(70L + i * 28L)
                    .setDuration(300L)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
        }
    }

    void closeSheet(boolean animate) {
        if (!open) {
            return;
        }
        open = false;
        cancelSheetAnimators();
        toolButton.setActivated(false);
        if (!animate) {
            scrim.setVisibility(View.GONE);
            scrim.setAlpha(0f);
            sheet.setVisibility(View.GONE);
            sheet.setTranslationY(0f);
            sheet.setAlpha(1f);
            sheet.setScaleX(1f);
            sheet.setScaleY(1f);
            return;
        }
        scrim.animate().alpha(0f).setDuration(180L)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    if (!open) {
                        scrim.setVisibility(View.GONE);
                    }
                }).start();
        float endY = sheet.getHeight() > 0 ? sheet.getHeight() + dp(48) : dp(520);
        sheet.animate().translationY(endY).alpha(0f).scaleX(0.98f).scaleY(0.98f)
                .setDuration(230L)
                .setInterpolator(new PathInterpolator(0.4f, 0f, 1f, 1f))
                .withEndAction(() -> {
                    if (!open) {
                        sheet.setVisibility(View.GONE);
                        sheet.setTranslationY(0f);
                        sheet.setAlpha(1f);
                        sheet.setScaleX(1f);
                        sheet.setScaleY(1f);
                    }
                }).start();
    }

    boolean closeIfOpen() {
        if (!open) {
            return false;
        }
        closeSheet(true);
        return true;
    }

    private void cancelSheetAnimators() {
        scrim.animate().cancel();
        sheet.animate().cancel();
        header.animate().cancel();
        for (View item : toolItems) {
            item.animate().cancel();
        }
    }

    private void onToolSelected(int toolId) {
        closeSheet(false);
        runTool(toolId);
    }

    void runTool(int toolId) {
        switch (toolId) {
            case ToolCatalog.TOOL_IMAGE_PDF:
                activity.openImagePicker();
                break;
            case ToolCatalog.TOOL_MERGE:
                pickMerge();
                break;
            case ToolCatalog.TOOL_SPLIT:
                pickSinglePdf(R.string.tool_split_pdf, this::chooseSplitMode);
                break;
            case ToolCatalog.TOOL_EDIT_PAGES:
                pickSinglePdf(R.string.tool_edit_pages, file ->
                        activity.startActivity(PdfEditorActivity.intentFor(activity, file)));
                break;
            case ToolCatalog.TOOL_WATERMARK:
                pickSinglePdf(R.string.tool_watermark, this::chooseWatermarkMode);
                break;
            case ToolCatalog.TOOL_PDF_IMAGES:
                pickSinglePdf(R.string.tool_pdf_images, this::exportPdfImages);
                break;
            case ToolCatalog.TOOL_COMPRESS:
                pickSinglePdf(R.string.tool_compress_pdf, this::compressPdf);
                break;
            case ToolCatalog.TOOL_TEXT:
                openTextPicker();
                break;
            case ToolCatalog.TOOL_LIBRARY:
                activity.showTab(MainActivity.TAB_LIBRARY);
                break;
            case ToolCatalog.TOOL_DOC:
                pickDocConvert();
                break;
            default:
                break;
        }
    }

    // ------------------------------------------------------------------
    // Tool flows
    // ------------------------------------------------------------------

    private List<File> pdfFiles() {
        return LocalFileOps.listPdfs(activity.pdfDirectory());
    }

    private void showMessage(CharSequence message) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.tool_sheet_title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void toast(int res) {
        Toast.makeText(activity, res, Toast.LENGTH_SHORT).show();
    }

    private void pickSinglePdf(int titleRes, final FileCallback callback) {
        final List<File> pdfs = pdfFiles();
        if (pdfs.isEmpty()) {
            showMessage(activity.getString(R.string.tool_no_pdf));
            return;
        }
        String[] names = new String[pdfs.size()];
        for (int i = 0; i < pdfs.size(); i++) {
            names[i] = pdfs.get(i).getName();
        }
        new AlertDialog.Builder(activity)
                .setTitle(titleRes)
                .setItems(names, (dialog, which) -> callback.onFile(pdfs.get(which)))
                .setNegativeButton(R.string.tool_cancel, null)
                .show();
    }

    private void pickMerge() {
        final List<File> pdfs = pdfFiles();
        if (pdfs.size() < 2) {
            showMessage(activity.getString(R.string.tool_need_two_pdfs));
            return;
        }
        final String[] names = new String[pdfs.size()];
        for (int i = 0; i < pdfs.size(); i++) {
            names[i] = pdfs.get(i).getName();
        }
        final boolean[] checked = new boolean[pdfs.size()];
        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.tool_merge_pick_title)
                .setMultiChoiceItems(names, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setNegativeButton(R.string.tool_cancel, null)
                .setPositiveButton(R.string.tool_merge_action, null)
                .create();
        dialog.setOnShowListener(d -> {
            Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            positive.setOnClickListener(v -> {
                List<File> selected = new ArrayList<>();
                for (int i = 0; i < pdfs.size(); i++) {
                    if (checked[i]) {
                        selected.add(pdfs.get(i));
                    }
                }
                if (selected.size() < 2) {
                    Toast.makeText(activity, R.string.tool_need_two_pdfs, Toast.LENGTH_SHORT).show();
                    return;
                }
                dialog.dismiss();
                startMerge(selected);
            });
        });
        dialog.show();
    }

    private void startMerge(final List<File> selected) {
        runAsync(R.string.tool_merging, () -> {
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
                    .format(new Date());
            File out = PdfTools.uniqueFile(activity.pdfDirectory(), "合并_" + stamp, ".pdf");
            PdfTools.merge(selected, out, null);
            int pages = PdfTools.pageCount(out);
            return activity.getString(R.string.tool_merge_done,
                    selected.size(), pages, out.getAbsolutePath());
        });
    }

    private void chooseSplitMode(final File pdf) {
        new AlertDialog.Builder(activity)
                .setTitle(R.string.tool_split_mode_title)
                .setItems(new CharSequence[]{
                                activity.getString(R.string.tool_split_extract),
                                activity.getString(R.string.tool_split_each)},
                        (dialog, which) -> {
                            if (which == 0) {
                                promptSplitRange(pdf);
                            } else {
                                startSplitEach(pdf);
                            }
                        })
                .setNegativeButton(R.string.tool_cancel, null)
                .show();
    }

    private void promptSplitRange(final File pdf) {
        final int pageCount;
        try {
            pageCount = PdfTools.pageCount(pdf);
        } catch (Exception e) {
            showMessage(activity.getString(R.string.tool_failed,
                    String.valueOf(e.getMessage())));
            return;
        }
        final EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint(R.string.tool_split_range_hint);
        input.setText(pageCount > 1 ? "1-" + pageCount : "1");
        input.setSelectAllOnFocus(true);
        FrameLayout container = new FrameLayout(activity);
        int padding = dp(20);
        container.setPadding(padding, dp(8), padding, 0);
        container.addView(input, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(activity)
                .setTitle(R.string.tool_split_range_title)
                .setView(container)
                .setPositiveButton(R.string.tool_confirm, (dialog, which) -> {
                    List<Integer> pages = PageRange.parse(input.getText().toString(), pageCount);
                    if (pages == null) {
                        toast(R.string.tool_split_invalid);
                        return;
                    }
                    startExtractPages(pdf, pages);
                })
                .setNegativeButton(R.string.tool_cancel, null)
                .show();
    }

    private void startExtractPages(final File pdf, final List<Integer> pages) {
        runAsync(R.string.tool_splitting, () -> {
            File out = PdfTools.uniqueFile(activity.pdfDirectory(),
                    PdfTools.baseName(pdf) + "_提取", ".pdf");
            PdfTools.extractPages(pdf, out, pages, null);
            return activity.getString(R.string.tool_split_done,
                    pages.size(), out.getAbsolutePath());
        });
    }

    private void startSplitEach(final File pdf) {
        runAsync(R.string.tool_splitting, () -> {
            List<File> outs = PdfTools.splitEachPage(pdf, activity.pdfDirectory(),
                    PdfTools.baseName(pdf) + "_拆分", null);
            StringBuilder paths = new StringBuilder();
            int show = Math.min(3, outs.size());
            for (int i = 0; i < show; i++) {
                if (i > 0) {
                    paths.append('\n');
                }
                paths.append(outs.get(i).getAbsolutePath());
            }
            if (outs.size() > show) {
                paths.append("\n…");
            }
            return activity.getString(R.string.tool_split_each_done, outs.size(), paths);
        });
    }

    private void chooseWatermarkMode(final File pdf) {
        new AlertDialog.Builder(activity)
                .setTitle(R.string.tool_watermark_mode_title)
                .setItems(new CharSequence[]{
                                activity.getString(R.string.tool_watermark_diagonal),
                                activity.getString(R.string.tool_watermark_footer)},
                        (dialog, which) ->
                        promptWatermarkText(pdf, which == 0
                                ? PdfTools.TEXT_DIAGONAL : PdfTools.TEXT_FOOTER))
                .setNegativeButton(R.string.tool_cancel, null)
                .show();
    }

    private void promptWatermarkText(final File pdf, final int mode) {
        final EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint(R.string.tool_watermark_text_hint);
        input.setText(R.string.tool_watermark_default);
        input.setSelectAllOnFocus(true);
        FrameLayout container = new FrameLayout(activity);
        int padding = dp(20);
        container.setPadding(padding, dp(8), padding, 0);
        container.addView(input, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(activity)
                .setTitle(R.string.tool_watermark_text_title)
                .setView(container)
                .setPositiveButton(R.string.tool_confirm, (dialog, which) -> {
                    String text = input.getText().toString().trim();
                    if (text.isEmpty()) {
                        toast(R.string.tool_watermark_text_hint);
                        return;
                    }
                    startAddText(pdf, mode, text);
                })
                .setNegativeButton(R.string.tool_cancel, null)
                .show();
    }

    private void startAddText(final File pdf, final int mode, final String text) {
        runAsync(R.string.tool_watermark_working, () -> {
            String suffix = mode == PdfTools.TEXT_FOOTER ? "_页脚" : "_水印";
            File out = PdfTools.uniqueFile(activity.pdfDirectory(),
                    PdfTools.baseName(pdf) + suffix, ".pdf");
            PdfTools.addText(pdf, out, text, mode, null);
            return activity.getString(R.string.tool_watermark_done, out.getAbsolutePath());
        });
    }

    private void exportPdfImages(final File pdf) {
        runAsync(R.string.tool_images_working, () -> {
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
                    .format(new Date());
            File dir = new File(new File(activity.pdfDirectory(), "导出图片"),
                    PdfTools.baseName(pdf) + "_" + stamp);
            List<File> files = PdfTools.exportImages(pdf, dir, null);
            return activity.getString(R.string.tool_images_done,
                    files.size(), dir.getAbsolutePath());
        });
    }

    private void compressPdf(final File pdf) {
        runAsync(R.string.tool_compress_working, () -> {
            long before = pdf.length();
            File out = PdfTools.uniqueFile(activity.pdfDirectory(),
                    PdfTools.baseName(pdf) + "_压缩", ".pdf");
            PdfTools.compress(pdf, out, null);
            long after = out.length();
            return activity.getString(R.string.tool_compress_done,
                    LocalFileOps.formatSize(before), LocalFileOps.formatSize(after),
                    out.getAbsolutePath());
        });
    }

    private List<File> listDocs() {
        File dir = activity.docDirectory();
        if (!dir.exists()) {
            dir.mkdirs();
        }
        List<File> docs = new ArrayList<>();
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (!child.isFile()) {
                    continue;
                }
                String lower = child.getName().toLowerCase(Locale.ROOT);
                if (lower.endsWith(".txt") || lower.endsWith(".md")) {
                    docs.add(child);
                }
            }
        }
        Collections.sort(docs, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                int byTime = Long.compare(b.lastModified(), a.lastModified());
                return byTime != 0 ? byTime : a.getName().compareTo(b.getName());
            }
        });
        return docs;
    }

    private List<File> listConvertDocs() {
        File dir = activity.docDirectory();
        if (!dir.exists()) {
            dir.mkdirs();
        }
        List<File> docs = new ArrayList<>();
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (!child.isFile()) {
                    continue;
                }
                String lower = child.getName().toLowerCase(Locale.ROOT);
                if (lower.endsWith(".txt") || lower.endsWith(".md")
                        || lower.endsWith(".html") || lower.endsWith(".htm")) {
                    docs.add(child);
                }
            }
        }
        Collections.sort(docs, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                int byTime = Long.compare(b.lastModified(), a.lastModified());
                return byTime != 0 ? byTime : a.getName().compareTo(b.getName());
            }
        });
        return docs;
    }

    private static String readTextFile(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    private void pickDocConvert() {
        final List<File> docs = listConvertDocs();
        String[] names = new String[docs.size() + 1];
        for (int i = 0; i < docs.size(); i++) {
            names[i] = docs.get(i).getName();
        }
        names[docs.size()] = activity.getString(R.string.tool_doc_paste);
        new AlertDialog.Builder(activity)
                .setTitle(R.string.tool_doc_pick_title)
                .setItems(names, (dialog, which) -> {
                    if (which < docs.size()) {
                        startDocConvertFile(docs.get(which));
                    } else {
                        promptDocPaste();
                    }
                })
                .setNegativeButton(R.string.tool_cancel, null)
                .show();
    }

    private void promptDocPaste() {
        final EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(5);
        input.setMaxLines(10);
        input.setHint(R.string.tool_doc_paste_hint);
        FrameLayout container = new FrameLayout(activity);
        int padding = dp(20);
        container.setPadding(padding, dp(8), padding, 0);
        container.addView(input, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(activity)
                .setTitle(R.string.tool_doc_paste_title)
                .setView(container)
                .setPositiveButton(R.string.tool_confirm, (dialog, which) ->
                        startDocConvertPaste(input.getText().toString()))
                .setNegativeButton(R.string.tool_cancel, null)
                .show();
    }

    private void startDocConvertPaste(final String raw) {
        runAsync(R.string.tool_doc_working, () -> {
            String text = raw == null ? "" : raw.trim();
            if (text.isEmpty()) {
                throw new IllegalArgumentException(activity.getString(R.string.tool_doc_failed_empty));
            }
            String lower = text.toLowerCase(Locale.ROOT);
            String formatted;
            if (lower.contains("<html") || lower.contains("<body")
                    || lower.contains("<article") || lower.contains("<p>")) {
                formatted = DocumentFormatter.htmlToFormattedText(text, DocumentFormatter.DEFAULT_WIDTH);
            } else {
                formatted = DocumentFormatter.markdownToFormattedText(text, DocumentFormatter.DEFAULT_WIDTH);
            }
            if (formatted == null || formatted.trim().isEmpty()) {
                throw new IllegalArgumentException(activity.getString(R.string.tool_doc_failed_empty));
            }
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
                    .format(new Date());
            File out = PdfTools.uniqueFile(activity.docDirectory(), "排版_" + stamp, ".txt");
            DocumentFormatter.writeDocument(out.getParentFile(), out.getName(), formatted + "\n");
            return activity.getString(R.string.tool_doc_done, out.getAbsolutePath());
        });
    }

    private void startDocConvertFile(final File file) {
        runAsync(R.string.tool_doc_working, () -> {
            String raw = readTextFile(file);
            String formatted = DocumentFormatter.convertDocument(
                    raw, file.getName(), DocumentFormatter.DEFAULT_WIDTH);
            if (formatted == null || formatted.trim().isEmpty()) {
                throw new IllegalArgumentException(activity.getString(R.string.tool_doc_failed_empty));
            }
            File out = PdfTools.uniqueFile(activity.docDirectory(),
                    PdfTools.baseName(file) + "_排版", ".txt");
            DocumentFormatter.writeDocument(out.getParentFile(), out.getName(), formatted + "\n");
            return activity.getString(R.string.tool_doc_done, out.getAbsolutePath());
        });
    }

    private void openTextPicker() {
        final List<File> docs = listDocs();
        final String[] names = new String[docs.size() + 1];
        for (int i = 0; i < docs.size(); i++) {
            names[i] = docs.get(i).getName();
        }
        names[docs.size()] = activity.getString(R.string.tool_text_new);
        new AlertDialog.Builder(activity)
                .setTitle(R.string.tool_text_pick_title)
                .setItems(names, (dialog, which) -> {
                    File target;
                    if (which < docs.size()) {
                        target = docs.get(which);
                    } else {
                        File dir = activity.docDirectory();
                        target = PdfTools.uniqueFile(dir, "未命名_"
                                + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
                                .format(new Date()), ".txt");
                    }
                    Intent intent = new Intent(activity, TextEditorActivity.class);
                    intent.putExtra(TextEditorActivity.EXTRA_PATH, target.getAbsolutePath());
                    activity.startActivity(intent);
                })
                .setNegativeButton(R.string.tool_cancel, null)
                .show();
    }

    private void runAsync(int progressRes, final Task task) {
        final AlertDialog progress = new AlertDialog.Builder(activity)
                .setTitle(R.string.tool_sheet_title)
                .setMessage(progressRes)
                .setCancelable(false)
                .show();
        new Thread(() -> {
            String message;
            try {
                message = task.run();
            } catch (Throwable t) {
                String reason = t.getMessage() == null
                        ? t.getClass().getSimpleName() : t.getMessage();
                message = activity.getString(R.string.tool_failed, reason);
            }
            final String finalMessage = message;
            ui.post(() -> {
                try {
                    if (progress.isShowing()) {
                        progress.dismiss();
                    }
                } catch (RuntimeException ignored) {
                    // Activity went away while the worker was running.
                }
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    showMessage(finalMessage);
                }
            });
        }, "doc-tool").start();
    }

    // ------------------------------------------------------------------
    // Test accessors
    // ------------------------------------------------------------------

    View toolButton() {
        return toolButton;
    }

    View sheet() {
        return sheet;
    }

    View scrim() {
        return scrim;
    }

    View header() {
        return header;
    }

    View toolItem(int toolId) {
        int index = ToolCatalog.indexOf(toolId);
        return index >= 0 && index < toolItems.size() ? toolItems.get(index) : null;
    }

    int toolItemCount() {
        return toolItems.size();
    }

    BlurBackdropView dockBlur() {
        return dockBlur;
    }

    BlurBackdropView sheetBlur() {
        return sheetBlur;
    }
}
