package com.douyin.extractor;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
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
    private File currentFile;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_text_editor);
        nameInput = findViewById(R.id.text_editor_name);
        bodyInput = findViewById(R.id.text_editor_body);
        titleView = findViewById(R.id.text_editor_title);
        Button back = findViewById(R.id.text_editor_back);
        Button save = findViewById(R.id.text_editor_save);
        back.setOnClickListener(v -> finish());
        save.setOnClickListener(v -> saveDocument());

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
