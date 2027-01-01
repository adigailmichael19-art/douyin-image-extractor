package com.douyin.extractor;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Simple UTF-8 text/markdown editor that edits documents in Documents/douyin_docs. */
public class TextEditorActivity extends Activity {

    static final String EXTRA_PATH = "doc_path";

    private EditText nameInput;
    private EditText bodyInput;
    private TextView titleView;
    private WebView previewWeb;
    private Button previewToggle;
    private File currentFile;
    private boolean previewMode;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable livePreviewTask = () -> {
        if (previewMode) renderPreview();
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_text_editor);
        nameInput = findViewById(R.id.text_editor_name);
        bodyInput = findViewById(R.id.text_editor_body);
        titleView = findViewById(R.id.text_editor_title);
        Button back = findViewById(R.id.text_editor_back);
        Button save = findViewById(R.id.text_editor_save);
        previewToggle = findViewById(R.id.text_editor_preview_toggle);
        previewWeb = findViewById(R.id.text_editor_preview);
        previewWeb.setBackgroundColor(0xFFFFFFFF);
        WebSettings ws = previewWeb.getSettings();
        ws.setJavaScriptEnabled(false);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setSupportZoom(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        back.setOnClickListener(v -> finish());
        save.setOnClickListener(v -> saveDocument());
        previewToggle.setOnClickListener(v -> togglePreview());
        bodyInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (!previewMode) return;
                ui.removeCallbacks(livePreviewTask);
                ui.postDelayed(livePreviewTask, 240L);
            }
        });
        nameInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (!previewMode) return;
                ui.removeCallbacks(livePreviewTask);
                ui.postDelayed(livePreviewTask, 240L);
            }
        });

        String path = getIntent().getStringExtra(EXTRA_PATH);
        if (path != null && !path.isEmpty()) {
            currentFile = new File(path);
        } else {
            currentFile = new File(documentDir(), getString(R.string.text_editor_default_name));
        }
        nameInput.setText(currentFile.getName());
        if (currentFile.exists() && currentFile.isFile()) {
            try {
                bodyInput.setText(readFile(currentFile));
            } catch (IOException e) {
                Toast.makeText(this, getString(R.string.text_editor_save_failed,
                        String.valueOf(e.getMessage())), Toast.LENGTH_SHORT).show();
            }
        }
        updateTitle();
    }

    private void togglePreview() {
        previewMode = !previewMode;
        previewWeb.setVisibility(previewMode ? View.VISIBLE : View.GONE);
        previewToggle.setText(previewMode ? R.string.text_editor_preview_close
                : R.string.text_editor_preview);
        if (previewMode) {
            renderPreview();
        } else {
            ui.removeCallbacks(livePreviewTask);
        }
    }

    private void renderPreview() {
        if (previewWeb == null) return;
        String name = nameInput.getText().toString().trim();
        if (name.isEmpty()) name = "未命名.md";
        String body = bodyInput.getText().toString();
        String ext = FilePreviewRenderer.extension(name);
        if (ext.isEmpty()) ext = currentFile == null ? "" : FilePreviewRenderer.extension(currentFile.getName());
        String html;
        if (body.trim().isEmpty()) {
            html = FilePreviewRenderer.pageShell(name,
                    "<p style=\"color:#64748b\">暂无内容，输入后这里会实时刷新预览。</p>", false);
        } else if (ext.equals("md") || ext.equals("markdown")) {
            html = RichTextMarkup.toStandaloneHtml(FilePreviewRenderer.baseName(name), body);
        } else {
            html = FilePreviewRenderer.buildHtml(name, FilePreviewRenderer.Kind.TEXT, body);
        }
        previewWeb.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
    }

    private File documentDir() {
        File base = getExternalFilesDir(android.os.Environment.DIRECTORY_DOCUMENTS);
        if (base == null) {
            base = getFilesDir();
        }
        return new File(base, "douyin_docs");
    }

    private void updateTitle() {
        if (titleView != null && currentFile != null) {
            titleView.setText(currentFile.getName());
        }
    }

    private static String readFile(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    boolean saveDocument() {
        String name = nameInput.getText().toString().trim();
        if (name.isEmpty()) {
            Toast.makeText(this, R.string.text_editor_invalid_name, Toast.LENGTH_SHORT).show();
            return false;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        if (!lower.contains(".")) {
            name = name + ".txt";
            lower = name.toLowerCase(Locale.ROOT);
        }
        if (!lower.endsWith(".txt") && !lower.endsWith(".md")) {
            Toast.makeText(this, R.string.text_editor_invalid_name, Toast.LENGTH_SHORT).show();
            return false;
        }
        name = PdfTools.sanitize(name);
        File dir = currentFile != null ? currentFile.getParentFile() : documentDir();
        if (dir == null) {
            dir = documentDir();
        }
        if (!dir.exists() && !dir.mkdirs()) {
            Toast.makeText(this, getString(R.string.text_editor_save_failed, dir.getAbsolutePath()),
                    Toast.LENGTH_SHORT).show();
            return false;
        }
        File target = new File(dir, name);
        try {
            byte[] bytes = bodyInput.getText().toString().getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream out = new FileOutputStream(target, false)) {
                out.write(bytes);
            }
            currentFile = target;
            updateTitle();
            Toast.makeText(this, getString(R.string.text_editor_saved, target.getAbsolutePath()),
                    Toast.LENGTH_SHORT).show();
            return true;
        } catch (IOException e) {
            Toast.makeText(this, getString(R.string.text_editor_save_failed,
                    String.valueOf(e.getMessage())), Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(livePreviewTask);
        if (previewWeb != null) {
            previewWeb.destroy();
            previewWeb = null;
        }
        super.onDestroy();
    }

    EditText nameInput() {
        return nameInput;
    }

    EditText bodyInput() {
        return bodyInput;
    }

    File currentFile() {
        return currentFile;
    }

    TextView titleView() {
        return titleView;
    }

    View saveButton() {
        return findViewById(R.id.text_editor_save);
    }
}
