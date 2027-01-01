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
 * 导出 DOCX / XLSX / 排版 TXT；使用 Noto Sans SC 字体资源做统一中文排版。
 */
public class DocumentToolsActivity extends Activity {
    private static final int REQUEST_OPEN = 4101;
    private EditText editor;
    private TextView status;
    private TextView info;
    private File sourceFile;
    private Typeface docFont;
    private View rootView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        PdfBoxText.init(this);
        docFont = Typeface.DEFAULT;
        buildUi();
        loadFontAsync();
    }

    /** 8MB 中文字体异步加载，避免首屏在主线程解析字体造成卡顿。 */
    private void loadFontAsync() {
        new Thread(() -> {
            Typeface loaded = null;
            try {
                loaded = Typeface.createFromAsset(getAssets(), "fonts/NotoSansSC-Regular.otf");
            } catch (Throwable ignored) {
                // Fall back to system font.
            }
            final Typeface result = loaded;
            if (result == null) return;
            runOnUiThread(() -> {
                docFont = result;
                applyTypeface(rootView, result);
            });
        }, "font-loader").start();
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
        intro.setText("独立文档处理区 · 支持 PDF / DOCX / XLSX / PPTX / TXT / MD / HTML。全部离线处理，查找替换保留 Office 原始结构，不上传文件。");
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
        row1.addView(actionButton("打开文档", true, v -> openDocument()), rowParams());
        row1.addView(actionButton("查找替换", false, v -> showReplaceDialog()), rowParams());
        body.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setPadding(0, dp(8), 0, 0);
        row2.addView(actionButton("导出 DOCX", false, v -> exportDocx()), rowParams());
        row2.addView(actionButton("导出 XLSX", false, v -> exportXlsx()), rowParams());
        body.addView(row2);

        LinearLayout row3 = new LinearLayout(this);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        row3.setPadding(0, dp(8), 0, 0);
        row3.addView(actionButton("排版 TXT", false, v -> exportTxt()), rowParams());
        row3.addView(actionButton("统计字数", false, v -> refreshStats()), rowParams());
        body.addView(row3);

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
        Uri uri = data.getData();
        String name = displayName(uri);
        File cache = new File(getCacheDir(), "wps_input_" + System.currentTimeMillis() + "_" + name);
        try (InputStream in = getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(cache)) {
            if (in == null) throw new java.io.IOException("无法读取所选文件");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) out.write(buffer, 0, read);
        } catch (Exception e) {
            toast("复制文件失败：" + e.getMessage());
            return;
        }
        loadFile(cache);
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
        return name.replace('/', '_');
    }

    private void loadFile(final File file) {
        status.setText("正在解析 " + file.getName() + " …");
        new Thread(() -> {
            try {
                final String text = OfficeDocumentToolkit.extractText(file);
                runOnUiThread(() -> {
                    sourceFile = file;
                    editor.setText(text);
                    status.setText("已打开 " + file.getName() + " · " + text.length() + " 字符（可编辑后导出）");
                    refreshStats();
                });
            } catch (final Exception e) {
                runOnUiThread(() -> {
                    status.setText("解析失败：" + e.getMessage());
                    toast("解析失败：" + e.getMessage());
                });
            }
        }).start();
    }

    private void showReplaceDialog() {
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
        if (find == null || find.isEmpty()) {
            toast("查找内容不能为空");
            return;
        }
        String ext = OfficeDocumentToolkit.extension(sourceFile);
        if (sourceFile != null && (ext.equals("docx") || ext.equals("xlsx") || ext.equals("pptx"))) {
            status.setText("正在保留原格式替换…");
            new Thread(() -> {
                try {
                    File out = outputFile("edited_" + System.currentTimeMillis() + "." + ext);
                    int count = OfficeDocumentToolkit.replaceTextInArchive(sourceFile, out, find, replace);
                    String text = OfficeDocumentToolkit.extractText(out);
                    runOnUiThread(() -> {
                        sourceFile = out;
                        editor.setText(text);
                        status.setText("已替换 " + count + " 处并保留原格式 → " + out.getName());
                        refreshStats();
                    });
                } catch (final Exception e) {
                    runOnUiThread(() -> status.setText("替换失败：" + e.getMessage()));
                }
            }).start();
        } else {
            String before = editor.getText().toString();
            int count = countOccurrences(before, find);
            editor.setText(before.replace(find, replace));
            status.setText("已替换 " + count + " 处（文本模式）");
            refreshStats();
        }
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
        final String text = editor.getText().toString();
        if (text.trim().isEmpty()) {
            toast("内容为空，无法导出");
            return;
        }
        status.setText("正在生成 DOCX…");
        new Thread(() -> {
            try {
                String[] lines = text.split("\\r?\\n", 2);
                String title = lines.length > 1 ? lines[0].trim() : "";
                String body = lines.length > 1 ? lines[1] : text;
                File out = outputFile("wps_" + stamp() + ".docx");
                OfficeDocumentToolkit.writeDocx(out, title, body);
                runOnUiThread(() -> status.setText("已导出 DOCX：" + out.getAbsolutePath()));
            } catch (final Exception e) {
                runOnUiThread(() -> status.setText("导出 DOCX 失败：" + e.getMessage()));
            }
        }).start();
    }

    private void exportXlsx() {
        final String text = editor.getText().toString();
        if (text.trim().isEmpty()) {
            toast("内容为空，无法导出");
            return;
        }
        status.setText("正在生成 XLSX…");
        new Thread(() -> {
            try {
                File out = outputFile("wps_" + stamp() + ".xlsx");
                OfficeDocumentToolkit.writeXlsx(out, text);
                runOnUiThread(() -> status.setText("已导出 XLSX：" + out.getAbsolutePath()));
            } catch (final Exception e) {
                runOnUiThread(() -> status.setText("导出 XLSX 失败：" + e.getMessage()));
            }
        }).start();
    }

    private void exportTxt() {
        final String text = editor.getText().toString();
        if (text.trim().isEmpty()) {
            toast("内容为空，无法导出");
            return;
        }
        status.setText("正在按 38 字宽排版…");
        new Thread(() -> {
            try {
                String formatted = DocumentFormatter.formatPlainText(text, 38);
                File out = outputFile("wps_" + stamp() + ".txt");
                OfficeDocumentToolkit.writeText(out, formatted);
                runOnUiThread(() -> status.setText("已导出排版 TXT：" + out.getAbsolutePath()));
            } catch (final Exception e) {
                runOnUiThread(() -> status.setText("导出 TXT 失败：" + e.getMessage()));
            }
        }).start();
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
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
