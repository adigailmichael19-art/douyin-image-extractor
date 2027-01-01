package com.douyin.extractor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 1.02 独立文档处理中心（与提取页分离）：WPS 风格离线文档能力。
 * 打开 PDF / DOCX / XLSX / PPTX / TXT / MD / HTML，预览编辑、保留格式查找替换、
 * 导出 DOCX / XLSX / 排版 TXT；内置黑体 / 宋体 / 手写三种离线预览字体并可切换。
 */
public class DocumentToolsActivity extends Activity {
    private static final int REQUEST_OPEN = 4101;
    private static final String[] DOC_FONT_FILES = {
            "fonts/NotoSansSC-Regular.otf",
            "fonts/NotoSerifSC-Regular.otf",
            "fonts/MaShanZheng-Regular.ttf"
    };
    private static final String[] DOC_FONT_NAMES = {"黑体", "宋体", "手写"};
    private static final Typeface[] FONT_CACHE = new Typeface[DOC_FONT_FILES.length];
    private EditText editor;
    private TextView status;
    private TextView info;
    private File sourceFile;
    private Typeface docFont;
    private View rootView;
    private Button openButton;
    private Button replaceButton;
    private Button exportDocxButton;
    private Button exportXlsxButton;
    private Button exportTxtButton;
    private Button fontButton;
    private boolean busy;
    private boolean fontLoading = true;
    private int docFontIndex = 0;
    private String lastLoadedText = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        PdfBoxText.init(this);
        docFont = Typeface.DEFAULT;
        buildUi();
        updateFontButton();
        loadInitialFontAsync();
    }

    /** 约 8MB 的中文字体全部异步加载并缓存，避免首屏主线程解析字体造成卡顿。 */
    private void loadInitialFontAsync() {
        fontLoading = true;
        final android.content.res.AssetManager assets = getAssets();
        new Thread(() -> {
            final Typeface result = loadFontFromAssets(assets, 0);
            postUi(() -> {
                fontLoading = false;
                if (result != null) {
                    docFont = result;
                    applyTypeface(rootView, result);
                    if (docFontIndex == 0) editor.setTypeface(result);
                }
                updateFontButton();
                syncFontButtonEnabled();
            });
        }, "font-loader").start();
    }

    private static Typeface loadFontFromAssets(android.content.res.AssetManager assets, int index) {
        synchronized (FONT_CACHE) {
            if (FONT_CACHE[index] != null) return FONT_CACHE[index];
        }
        Typeface loaded = null;
        try {
            loaded = Typeface.createFromAsset(assets, DOC_FONT_FILES[index]);
        } catch (Throwable ignored) {
            // Fall back to system font.
        }
        if (loaded != null) {
            synchronized (FONT_CACHE) {
                if (FONT_CACHE[index] == null) FONT_CACHE[index] = loaded;
            }
        }
        return loaded;
    }

    private void updateFontButton() {
        if (fontButton == null) return;
        if (fontLoading) {
            fontButton.setText("预览字体加载中…");
        } else {
            fontButton.setText("预览字体：" + DOC_FONT_NAMES[docFontIndex] + "（点击切换）");
        }
    }

    private void syncFontButtonEnabled() {
        if (fontButton == null) return;
        boolean enabled = !busy && !fontLoading;
        fontButton.setEnabled(enabled);
        fontButton.setAlpha(enabled ? 1f : 0.45f);
    }

    /** 在 黑体 / 宋体 / 手写 三种文档预览字体间循环切换；字体仅影响编辑区预览与 TXT 排版显示。 */
    private void cycleDocumentFont() {
        if (busy || fontLoading) return;
        final int next = (docFontIndex + 1) % DOC_FONT_FILES.length;
        Typeface cached;
        synchronized (FONT_CACHE) {
            cached = FONT_CACHE[next];
        }
        if (cached != null) {
            applyDocumentFont(next, cached);
            return;
        }
        fontLoading = true;
        updateFontButton();
        syncFontButtonEnabled();
        final android.content.res.AssetManager assets = getAssets();
        new Thread(() -> {
            final Typeface loaded = loadFontFromAssets(assets, next);
            postUi(() -> {
                fontLoading = false;
                if (loaded != null) {
                    applyDocumentFont(next, loaded);
                } else {
                    toast("字体加载失败，继续使用当前字体");
                }
                updateFontButton();
                syncFontButtonEnabled();
            });
        }, "font-switch-loader").start();
    }

    private void applyDocumentFont(int index, Typeface typeface) {
        docFontIndex = index;
        docFont = typeface;
        if (editor != null) {
            editor.setTypeface(typeface);
            editor.setTextSize(index == 2 ? 16f : 14f);
        }
        updateFontButton();
        toast("预览字体已切换为：" + DOC_FONT_NAMES[index]);
    }

    private void applyTypeface(View view, Typeface typeface) {
        if (view == null || typeface == null) return;
        if (view instanceof TextView) {
            ((TextView) view).setTypeface(typeface,
                    ((TextView) view).getTypeface() == null ? Typeface.NORMAL
                            : ((TextView) view).getTypeface().getStyle());
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyTypeface(group.getChildAt(i), typeface);
            }
        }
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radiusDp));
        return bg;
    }

    private Button actionButton(String label, boolean primary, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(13f);
        button.setTextColor(primary ? 0xFFFFFFFF : 0xFF0F172A);
        button.setBackground(rounded(primary ? 0xFF1D4ED8 : 0xFFFFFFFF, 14f));
        button.setPadding(dp(10), 0, dp(10), 0);
        button.setMinHeight(dp(44));
        button.setOnClickListener(listener);
        return button;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFF4F6FB);
        root.setFitsSystemWindows(true);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(14), dp(12), dp(14), dp(10));
        header.setBackgroundColor(0xFF0F172A);
        Button back = actionButton("← 返回", false, v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(76), dp(40)));
        TextView title = new TextView(this);
        title.setText("WPS 文档工具箱");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(18f);
        title.setTypeface(docFont, Typeface.BOLD);
        title.setPadding(dp(12), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14), dp(12), dp(14), dp(24));
        scroll.addView(body);

        TextView intro = new TextView(this);
        intro.setText("独立文档处理区 · 支持 PDF / DOCX / XLSX / PPTX / TXT / MD / HTML。全部离线处理，查找替换保留 Office 原始结构，不上传文件；内置黑体 / 宋体 / 手写三种离线预览字体。");
        intro.setTextSize(12.5f);
        intro.setTextColor(0xFF475569);
        intro.setTypeface(docFont);
        intro.setLineSpacing(dp(2), 1f);
        body.addView(intro);

        status = new TextView(this);
        status.setText("尚未打开文档");
        status.setTextSize(13f);
        status.setTextColor(0xFF1D4ED8);
        status.setTypeface(docFont);
        status.setPadding(0, dp(10), 0, dp(8));
        body.addView(status);

        info = new TextView(this);
        info.setText("字数：0 · 词数：0 · 段落：0");
        info.setTextSize(12f);
        info.setTextColor(0xFF64748B);
        info.setTypeface(docFont);
        body.addView(info);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setPadding(0, dp(10), 0, 0);
        openButton = actionButton("打开文档", true, v -> openDocument());
        replaceButton = actionButton("查找替换", false, v -> showReplaceDialog());
        row1.addView(openButton, rowParams());
        row1.addView(replaceButton, rowParams());
        body.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setPadding(0, dp(8), 0, 0);
        exportDocxButton = actionButton("导出 DOCX", false, v -> exportDocx());
        exportXlsxButton = actionButton("导出 XLSX", false, v -> exportXlsx());
        row2.addView(exportDocxButton, rowParams());
        row2.addView(exportXlsxButton, rowParams());
        body.addView(row2);

        LinearLayout row3 = new LinearLayout(this);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        row3.setPadding(0, dp(8), 0, 0);
        exportTxtButton = actionButton("排版 TXT", false, v -> exportTxt());
        row3.addView(exportTxtButton, rowParams());
        row3.addView(actionButton("统计字数", false, v -> refreshStats()), rowParams());
        body.addView(row3);

        LinearLayout row4 = new LinearLayout(this);
        row4.setOrientation(LinearLayout.HORIZONTAL);
        row4.setPadding(0, dp(8), 0, 0);
        fontButton = actionButton("预览字体：黑体（点击切换）", false, v -> cycleDocumentFont());
        fontButton.setEnabled(false);
        fontButton.setAlpha(0.45f);
        LinearLayout.LayoutParams fontLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fontLp.setMargins(dp(4), 0, dp(4), 0);
        row4.addView(fontButton, fontLp);
        body.addView(row4);

        editor = new EditText(this);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setTextSize(14f);
        editor.setTextColor(0xFF0F172A);
        editor.setHint("打开文档后可在此编辑文本，再导出 DOCX / XLSX / 排版 TXT…");
        editor.setTypeface(docFont);
        editor.setBackground(rounded(0xFFFFFFFF, 16f));
        editor.setPadding(dp(14), dp(14), dp(14), dp(14));
        editor.setMinHeight(dp(300));
        LinearLayout.LayoutParams editorLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        editorLp.topMargin = dp(12);
        body.addView(editor, editorLp);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        rootView = root;
        setContentView(root);
    }

    private LinearLayout.LayoutParams rowParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(4), 0, dp(4), 0);
        return lp;
    }

    private void openDocument() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                "text/plain", "text/markdown", "text/html"
        });
        try {
            startActivityForResult(intent, REQUEST_OPEN);
        } catch (RuntimeException e) {
            toast("无法打开系统文件选择器：" + e.getMessage());
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_OPEN || resultCode != RESULT_OK || data == null
                || data.getData() == null) {
            return;
        }
        openFromUri(data.getData(), displayName(data.getData()));
    }

    private String displayName(Uri uri) {
        String name = "document";
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    String value = cursor.getString(index);
                    if (value != null && !value.isEmpty()) name = value;
                }
            }
        } catch (Exception ignored) {
            // Fall back to last path segment.
        }
        if ("document".equals(name) && uri.getLastPathSegment() != null) {
            name = uri.getLastPathSegment().replace('/', '_');
        }
        return name.replace('/', '_').replace('\\', '_');
    }

    /** 在后台线程复制并解析所选文档，避免大文件阻塞主线程或重复点击串台。 */
    private void openFromUri(final Uri uri, final String name) {
        if (busy) return;
        setBusy(true);
        status.setText("正在解析 " + name + " …");
        new Thread(() -> {
            final File cache = new File(getCacheDir(),
                    "wps_input_" + System.currentTimeMillis() + "_" + name);
            try (InputStream in = getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(cache)) {
                if (in == null) throw new java.io.IOException("无法读取所选文件");
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) >= 0) out.write(buffer, 0, read);
                final String text = OfficeDocumentToolkit.extractText(cache);
                postUi(() -> {
                    sourceFile = cache;
                    lastLoadedText = text;
                    editor.setText(text);
                    status.setText("已打开 " + cache.getName() + " · " + text.length() + " 字符（可编辑后导出）");
                    refreshStats();
                    setBusy(false);
                });
            } catch (final Exception e) {
                //noinspection ResultOfMethodCallIgnored
                cache.delete();
                postUi(() -> {
                    status.setText("解析失败：" + e.getMessage());
                    toast("解析失败：" + e.getMessage());
                    setBusy(false);
                });
            }
        }, "doc-open").start();
    }

    private void postUi(Runnable action) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            action.run();
        });
    }

    /** 任务进行中锁定打开/替换/导出与编辑区，避免并发写同一文件或旧结果覆盖新内容。 */
    private void setBusy(boolean value) {
        busy = value;
        Button[] buttons = {openButton, replaceButton, exportDocxButton, exportXlsxButton, exportTxtButton};
        for (Button button : buttons) {
            if (button == null) continue;
            button.setEnabled(!value);
            button.setAlpha(value ? 0.45f : 1f);
        }
        syncFontButtonEnabled();
        if (editor != null) editor.setEnabled(!value);
    }

    private void showReplaceDialog() {
        if (busy) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        final EditText find = new EditText(this);
        find.setHint("查找内容");
        final EditText replace = new EditText(this);
        replace.setHint("替换为");
        box.addView(find);
        box.addView(replace);
        new AlertDialog.Builder(this)
                .setTitle("查找替换（DOCX/XLSX/PPTX 保留格式）")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("替换", (dialog, which) -> applyReplace(
                        find.getText().toString(), replace.getText().toString()))
                .show();
    }

    private void applyReplace(final String find, final String replace) {
        if (busy) return;
        if (find == null || find.isEmpty()) {
            toast("查找内容不能为空");
            return;
        }
        final File currentFile = sourceFile;
        String ext = OfficeDocumentToolkit.extension(currentFile);
        if (currentFile != null && (ext.equals("docx") || ext.equals("xlsx") || ext.equals("pptx"))) {
            String currentText = editor.getText().toString();
            if (!currentText.equals(lastLoadedText)) {
                new AlertDialog.Builder(this)
                        .setTitle("文本有未保存的编辑")
                        .setMessage("保留格式替换会基于原文件重新生成，编辑区里手工修改的内容将被替换结果覆盖。是否继续？")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("继续替换", (dialog, which) ->
                                replaceInArchive(currentFile, ext, find, replace))
                        .show();
            } else {
                replaceInArchive(currentFile, ext, find, replace);
            }
        } else {
            String before = editor.getText().toString();
            int count = countOccurrences(before, find);
            String after = before.replace(find, replace);
            editor.setText(after);
            lastLoadedText = after;
            status.setText(count == 0 ? "未找到匹配内容（文本模式）"
                    : "已替换 " + count + " 处（文本模式）");
            refreshStats();
        }
    }

    private void replaceInArchive(final File source, final String ext,
                                  final String find, final String replace) {
        if (busy) return;
        setBusy(true);
        status.setText("正在保留原格式替换…");
        new Thread(() -> {
            File out = outputFile("edited_" + System.currentTimeMillis() + "." + ext);
            try {
                int count = OfficeDocumentToolkit.replaceTextInArchive(source, out, find, replace);
                final String text = OfficeDocumentToolkit.extractText(out);
                postUi(() -> {
                    sourceFile = out;
                    lastLoadedText = text;
                    editor.setText(text);
                    status.setText("已替换 " + count + " 处并保留原格式 → " + out.getName());
                    refreshStats();
                    setBusy(false);
                });
            } catch (final Exception e) {
                //noinspection ResultOfMethodCallIgnored
                out.delete();
                postUi(() -> {
                    status.setText("替换失败：" + e.getMessage());
                    setBusy(false);
                });
            }
        }, "doc-replace").start();
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int at = text.indexOf(needle, from);
            if (at < 0) break;
            count++;
            from = at + needle.length();
        }
        return count;
    }

    private void exportDocx() {
        if (busy) return;
        final String text = editor.getText().toString();
        if (text.trim().isEmpty()) {
            toast("内容为空，无法导出");
            return;
        }
        setBusy(true);
        status.setText("正在生成 DOCX…");
        new Thread(() -> {
            try {
                String[] lines = text.split("\\r?\\n", 2);
                String title = lines.length > 1 ? lines[0].trim() : "";
                String body = lines.length > 1 ? lines[1] : text;
                final File out = outputFile("wps_" + stamp() + ".docx");
                OfficeDocumentToolkit.writeDocx(out, title, body);
                postUi(() -> {
                    status.setText("已导出 DOCX：" + out.getAbsolutePath());
                    setBusy(false);
                });
            } catch (final Exception e) {
                postUi(() -> {
                    status.setText("导出 DOCX 失败：" + e.getMessage());
                    setBusy(false);
                });
            }
        }, "doc-export-docx").start();
    }

    private void exportXlsx() {
        if (busy) return;
        final String text = editor.getText().toString();
        if (text.trim().isEmpty()) {
            toast("内容为空，无法导出");
            return;
        }
        setBusy(true);
        status.setText("正在生成 XLSX…");
        new Thread(() -> {
            try {
                final File out = outputFile("wps_" + stamp() + ".xlsx");
                OfficeDocumentToolkit.writeXlsx(out, text);
                postUi(() -> {
                    status.setText("已导出 XLSX：" + out.getAbsolutePath());
                    setBusy(false);
                });
            } catch (final Exception e) {
                postUi(() -> {
                    status.setText("导出 XLSX 失败：" + e.getMessage());
                    setBusy(false);
                });
            }
        }, "doc-export-xlsx").start();
    }

    private void exportTxt() {
        if (busy) return;
        final String text = editor.getText().toString();
        if (text.trim().isEmpty()) {
            toast("内容为空，无法导出");
            return;
        }
        setBusy(true);
        status.setText("正在按 38 字宽排版…");
        new Thread(() -> {
            try {
                String formatted = DocumentFormatter.formatPlainText(text, 38);
                final File out = outputFile("wps_" + stamp() + ".txt");
                OfficeDocumentToolkit.writeText(out, formatted);
                postUi(() -> {
                    status.setText("已导出排版 TXT：" + out.getAbsolutePath());
                    setBusy(false);
                });
            } catch (final Exception e) {
                postUi(() -> {
                    status.setText("导出 TXT 失败：" + e.getMessage());
                    setBusy(false);
                });
            }
        }, "doc-export-txt").start();
    }

    private void refreshStats() {
        OfficeDocumentToolkit.Stats stats = OfficeDocumentToolkit.stats(editor.getText().toString());
        info.setText("字数：" + stats.chars + " · 词数：" + stats.words
                + " · 段落：" + stats.paragraphs + " · 行数：" + stats.lines);
    }

    private File outputDir() {
        File base = getExternalFilesDir(android.os.Environment.DIRECTORY_DOCUMENTS);
        File dir = new File(base == null ? getFilesDir() : base, "wps_lab");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private File outputFile(String name) {
        return new File(outputDir(), name);
    }

    private static String stamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(new Date());
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
