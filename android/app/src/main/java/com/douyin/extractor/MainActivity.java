package com.douyin.extractor;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {

    static final int TAB_EXTRACT = 0;
    static final int TAB_GALLERY = 1;
    static final int TAB_SETTINGS = 2;

    private static final int REQUEST_PDF_IMAGES = 1001;
    private static final int REQUEST_STORAGE = 1002;
    private static final String GALLERY_ALBUM = "DouyinExtractor";
    static final String REPO_URL = "https://github.com/adigailmichael19-art/douyin-image-extractor";
    private static final Pattern URL_PATTERN =
            Pattern.compile("https?://[^\\s，。；、“”‘’）)】]+");

    /** Test seam: points the extractor at a local mock of the Douyin endpoints. */
    static volatile Extractor.Config extractorConfigOverride;

    private EditText linksInput;
    private EditText cookieInput;
    private CheckBox downloadVideo;
    private Button extractButton;
    private Button stopButton;
    private Button pdfButton;
    private Button clearButton;
    private Button pasteButton;
    private Button clearInputButton;
    private TextView clipboardHint;
    private View advancedPanel;
    private TextView advancedArrow;
    private TextView logView;
    private TextView statusView;
    private TextView progressPercent;
    private ProgressBar progress;

    private View panelExtract;
    private View panelGallery;
    private View panelSettings;
    private View tabExtract;
    private View tabGallery;
    private View tabSettings;
    private TextView tabExtractLabel;
    private TextView tabGalleryLabel;
    private TextView tabSettingsLabel;
    private ImageView tabExtractIcon;
    private ImageView tabGalleryIcon;
    private ImageView tabSettingsIcon;
    private int currentTab = TAB_EXTRACT;

    private CheckBox clipboardSwitch;
    private CheckBox githubEnabled;
    private EditText githubRepo;
    private EditText githubBranch;
    private EditText githubPrefix;
    private EditText githubToken;
    private TextView githubStatus;

    private AppSettings settings;
    private GalleryController gallery;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Thread worker;
    private volatile Extractor extractor;
    private volatile boolean stopRequested;
    private List<Uri> pendingImages = new ArrayList<>();
    private final List<Uri> publishedUris = new ArrayList<>();
    private volatile Uri firstPublishedUri;
    private volatile boolean firstPublishedIsVideo;
    private boolean storageChecked;
    private boolean pendingStart;
    private volatile File lastSaveDir;
    private String lastClipboardText = "";

    /** One work that should be pushed to GitHub once extraction has finished. */
    private static final class PendingPush {
        final File dir;
        final String awemeId;
        final File pdf;

        PendingPush(File dir, String awemeId, File pdf) {
            this.dir = dir;
            this.awemeId = awemeId;
            this.pdf = pdf;
        }
    }

    private File outputDir(String type, String child) {
        File base = getExternalFilesDir(type);
        if (base == null) {
            base = getExternalFilesDir(null);
        }
        if (base == null) {
            base = getFilesDir();
        }
        return new File(base, child);
    }

    File galleryRoot() {
        return outputDir(Environment.DIRECTORY_DOWNLOADS, "douyin_extractor");
    }

    File pdfDirectory() {
        return outputDir(Environment.DIRECTORY_DOCUMENTS, "douyin_pdfs");
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (BuildConfig.DEBUG) {
            // Debug-only on-device WebView inspection; release keeps it off.
            WebView.setWebContentsDebuggingEnabled(true);
        }
        setContentView(R.layout.activity_main);
        settings = AppSettings.from(this);

        linksInput = findViewById(R.id.links_input);
        if (BuildConfig.DEBUG) {
            // Debug-only test entry: prefill a real link without relying on the IME.
            String debugLink = getIntent().getStringExtra("debug_link");
            if (debugLink != null && !debugLink.isEmpty()) {
                linksInput.setText(debugLink);
            }
        }
        cookieInput = findViewById(R.id.cookie_input);
        downloadVideo = findViewById(R.id.download_video);
        extractButton = findViewById(R.id.extract_button);
        stopButton = findViewById(R.id.stop_button);
        pdfButton = findViewById(R.id.pdf_button);
        clearButton = findViewById(R.id.clear_button);
        pasteButton = findViewById(R.id.paste_button);
        clearInputButton = findViewById(R.id.clear_input_button);
        clipboardHint = findViewById(R.id.clipboard_hint);
        advancedPanel = findViewById(R.id.advanced_panel);
        advancedArrow = findViewById(R.id.advanced_arrow);
        logView = findViewById(R.id.log_view);
        statusView = findViewById(R.id.status_view);
        progressPercent = findViewById(R.id.progress_percent);
        progress = findViewById(R.id.progress);

        panelExtract = findViewById(R.id.panel_extract);
        panelGallery = findViewById(R.id.panel_gallery);
        panelSettings = findViewById(R.id.panel_settings);
        tabExtract = findViewById(R.id.tab_extract);
        tabGallery = findViewById(R.id.tab_gallery);
        tabSettings = findViewById(R.id.tab_settings);
        tabExtractLabel = findViewById(R.id.tab_extract_label);
        tabGalleryLabel = findViewById(R.id.tab_gallery_label);
        tabSettingsLabel = findViewById(R.id.tab_settings_label);
        tabExtractIcon = findViewById(R.id.tab_extract_icon);
        tabGalleryIcon = findViewById(R.id.tab_gallery_icon);
        tabSettingsIcon = findViewById(R.id.tab_settings_icon);

        clipboardSwitch = findViewById(R.id.clipboard_switch);
        githubEnabled = findViewById(R.id.github_enabled);
        githubRepo = findViewById(R.id.github_repo);
        githubBranch = findViewById(R.id.github_branch);
        githubPrefix = findViewById(R.id.github_prefix);
        githubToken = findViewById(R.id.github_token);
        githubStatus = findViewById(R.id.github_status);

        gallery = new GalleryController(this, panelGallery);

        extractButton.setOnClickListener(v -> startExtraction());
        stopButton.setOnClickListener(v -> stopExtraction());
        pdfButton.setOnClickListener(v -> openImagePicker());
        clearButton.setOnClickListener(v -> {
            logView.setText(R.string.log_cleared);
            Toast.makeText(this, R.string.log_cleared_toast, Toast.LENGTH_SHORT).show();
        });
        pasteButton.setOnClickListener(v -> pasteFromClipboard());
        clearInputButton.setOnClickListener(v -> {
            linksInput.setText("");
            clipboardHint.setVisibility(View.GONE);
        });
        findViewById(R.id.advanced_toggle).setOnClickListener(v -> toggleAdvanced());
        findViewById(R.id.open_gallery_button).setOnClickListener(v -> showTab(TAB_GALLERY));

        tabExtract.setOnClickListener(v -> showTab(TAB_EXTRACT));
        tabGallery.setOnClickListener(v -> showTab(TAB_GALLERY));
        tabSettings.setOnClickListener(v -> showTab(TAB_SETTINGS));

        bindSettings();
        showTab(TAB_EXTRACT);
        handleIncomingIntent(getIntent());
    }

    private void bindSettings() {
        clipboardSwitch.setChecked(settings.clipboardAutoFill());
        if (settings.githubEnabled() && !TokenStore.has(this)) {
            // 没有令牌就不可能自动推送；把上次留下的开关状态纠正掉。
            settings.setGithubEnabled(false);
        }
        githubEnabled.setChecked(settings.githubEnabled());
        githubRepo.setText(settings.githubRepo());
        githubBranch.setText(settings.githubBranch());
        githubPrefix.setText(settings.githubPrefix());
        ((TextView) findViewById(R.id.about_version)).setText(
                getString(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE));
        findViewById(R.id.about_repo).setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(REPO_URL)));
            } catch (RuntimeException ignored) {
                // 手机上没有浏览器时忽略。
            }
        });
        refreshTokenStatus();

        clipboardSwitch.setOnCheckedChangeListener((button, checked) -> {
            settings.setClipboardAutoFill(checked);
            if (!checked) {
                clipboardHint.setVisibility(View.GONE);
            }
        });
        githubEnabled.setOnCheckedChangeListener((button, checked) -> {
            if (checked && !TokenStore.has(this)) {
                githubEnabled.setChecked(false);
                githubStatus.setText(R.string.github_status_no_token);
                Toast.makeText(this, R.string.github_status_no_token, Toast.LENGTH_SHORT).show();
                return;
            }
            saveGithubFields();
            settings.setGithubEnabled(checked);
        });
        findViewById(R.id.token_save).setOnClickListener(v -> saveToken());
        findViewById(R.id.token_clear).setOnClickListener(v -> clearToken());
        findViewById(R.id.github_test).setOnClickListener(v -> testGithubConnection());
    }

    private void saveGithubFields() {
        settings.setGithubRepo(githubRepo.getText().toString().trim());
        settings.setGithubBranch(githubBranch.getText().toString().trim());
        settings.setGithubPrefix(githubPrefix.getText().toString().trim());
    }

    void saveToken() {
        String token = githubToken.getText().toString().trim();
        if (token.isEmpty()) {
            githubStatus.setText(R.string.github_status_no_token);
            return;
        }
        saveGithubFields();
        try {
            TokenStore.save(this, token);
            githubToken.setText("");
            githubStatus.setText(R.string.github_status_saved);
        } catch (RuntimeException e) {
            githubStatus.setText("令牌保存失败: " + e.getMessage());
        }
    }

    void clearToken() {
        TokenStore.clear(this);
        githubToken.setText("");
        if (githubEnabled.isChecked()) {
            githubEnabled.setChecked(false);
        }
        settings.setGithubEnabled(false);
        githubStatus.setText(R.string.github_status_cleared);
    }

    void testGithubConnection() {
        saveGithubFields();
        final String token = TokenStore.load(this);
        if (token == null) {
            githubStatus.setText(R.string.github_status_no_token);
            return;
        }
        final String repo = settings.githubRepo();
        final String branch = settings.githubBranch();
        githubStatus.setText("正在测试连接…");
        new Thread(() -> {
            GitHubPublisher.Result result = GitHubPublisher.validate(token, repo, branch);
            handler.post(() -> githubStatus.setText(result.message));
        }, "github-validate").start();
    }

    private void refreshTokenStatus() {
        githubStatus.setText(TokenStore.has(this)
                ? R.string.github_status_saved : R.string.github_status_empty);
    }

    void showTab(int index) {
        currentTab = index;
        panelExtract.setVisibility(index == TAB_EXTRACT ? View.VISIBLE : View.GONE);
        panelGallery.setVisibility(index == TAB_GALLERY ? View.VISIBLE : View.GONE);
        panelSettings.setVisibility(index == TAB_SETTINGS ? View.VISIBLE : View.GONE);
        styleTab(tabExtractLabel, tabExtractIcon, index == TAB_EXTRACT);
        styleTab(tabGalleryLabel, tabGalleryIcon, index == TAB_GALLERY);
        styleTab(tabSettingsLabel, tabSettingsIcon, index == TAB_SETTINGS);
        if (index == TAB_GALLERY) {
            gallery.refresh();
        }
    }

    private void styleTab(TextView label, ImageView icon, boolean selected) {
        int color = getColor(selected ? R.color.accent : R.color.muted);
        label.setTextColor(color);
        label.getPaint().setFakeBoldText(selected);
        icon.setColorFilter(color);
    }

    int currentTab() {
        return currentTab;
    }

    GalleryController gallery() {
        return gallery;
    }

    AppSettings settings() {
        return settings;
    }

    void refreshGallery() {
        gallery.refresh();
    }

    private void toggleAdvanced() {
        boolean show = advancedPanel.getVisibility() != View.VISIBLE;
        advancedPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        advancedArrow.setText(show ? R.string.collapse : R.string.expand);
    }

    @Override
    public void onBackPressed() {
        if (currentTab == TAB_GALLERY && gallery.isWorkOpen()) {
            gallery.closeWork();
            return;
        }
        if (currentTab != TAB_EXTRACT) {
            showTab(TAB_EXTRACT);
            return;
        }
        super.onBackPressed();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            applyClipboardIfNeeded();
        }
    }

    /**
     * Reads the clipboard and fills the input when it holds a Douyin link that
     * is not already there. Called whenever the window regains focus, which is
     * also the only moment Android lets an app read the clipboard.
     */
    void applyClipboardIfNeeded() {
        if (settings == null || linksInput == null || !settings.clipboardAutoFill()) {
            return;
        }
        String clip = readClipboardText();
        ClipboardLinkDetector.Decision decision = ClipboardLinkDetector.decide(
                clip, linksInput.getText().toString(), lastClipboardText);
        switch (decision.kind) {
            case FILL:
                linksInput.setText(decision.text);
                linksInput.setSelection(linksInput.getText().length());
                lastClipboardText = clip;
                clipboardHint.setText(R.string.clipboard_filled);
                clipboardHint.setVisibility(View.VISIBLE);
                break;
            case APPEND:
                linksInput.setText(linksInput.getText().toString().trim()
                        + "\n" + decision.text);
                linksInput.setSelection(linksInput.getText().length());
                lastClipboardText = clip;
                clipboardHint.setText(R.string.clipboard_appended);
                clipboardHint.setVisibility(View.VISIBLE);
                break;
            default:
                clipboardHint.setVisibility(View.GONE);
                break;
        }
    }

    private String readClipboardText() {
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null || !clipboard.hasPrimaryClip()) {
            return "";
        }
        if (clipboard.getPrimaryClip() == null || clipboard.getPrimaryClip().getItemCount() == 0) {
            return "";
        }
        CharSequence text = clipboard.getPrimaryClip().getItemAt(0).coerceToText(this);
        return text == null ? "" : text.toString().trim();
    }

    private void pasteFromClipboard() {
        String text = readClipboardText();
        if (text.isEmpty()) {
            Toast.makeText(this, "剪贴板为空", Toast.LENGTH_SHORT).show();
            return;
        }
        String current = linksInput.getText().toString().trim();
        linksInput.setText(current.isEmpty() ? text : current + "\n" + text);
        linksInput.setSelection(linksInput.getText().length());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    /** Lets the user share a Douyin post straight into the app from the share sheet. */
    private void handleIncomingIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) {
            return;
        }
        CharSequence shared = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (shared == null || shared.toString().trim().isEmpty()) {
            return;
        }
        String text = shared.toString().trim();
        showTab(TAB_EXTRACT);
        linksInput.setText(text);
        if (linksInput.getText().length() > 0) {
            Toast.makeText(this, "已粘贴分享内容, 点击开始提取", Toast.LENGTH_SHORT).show();
        }
    }

    private List<String> collectLinks() {
        List<String> links = new ArrayList<>();
        String[] lines = linksInput.getText().toString().split("\\r?\\n");
        for (String line : lines) {
            String trimmed = line.trim();
            Matcher matcher = URL_PATTERN.matcher(trimmed);
            if (!trimmed.isEmpty() && matcher.find()) {
                links.add(trimmed);
            }
        }
        return links;
    }

    private void startExtraction() {
        List<String> links = collectLinks();
        if (links.isEmpty()) {
            Toast.makeText(this, "请先粘贴至少一个有效的抖音链接", Toast.LENGTH_SHORT).show();
            return;
        }

        // Android 7-9 need the legacy write permission for the public gallery copy.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && !storageChecked
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            storageChecked = true;
            pendingStart = true;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_STORAGE);
            return;
        }
        beginExtraction(links);
    }

    private void beginExtraction(List<String> links) {
        File root = galleryRoot();
        if (!root.exists() && !root.mkdirs()) {
            Toast.makeText(this, "输出目录无法创建", Toast.LENGTH_SHORT).show();
            return;
        }

        publishedUris.clear();
        firstPublishedUri = null;
        firstPublishedIsVideo = false;
        lastSaveDir = null;
        stopRequested = false;
        setExtractionWorking(true);
        logView.setText("");
        postProgress(0, 100);
        postLog("===== 开始提取, 共 " + links.size() + " 个链接 =====");
        postStatus("正在处理");

        String cookie = cookieInput.getText().toString();
        boolean includeVideo = downloadVideo.isChecked();
        final Extractor instance;
        try {
            Extractor.Config override = extractorConfigOverride;
            instance = override == null
                    ? new Extractor(cookie, includeVideo)
                    : new Extractor(cookie, includeVideo, override);
        } catch (Throwable t) {
            postLog("[失败] 提取器初始化失败: " + t.getClass().getSimpleName()
                    + (t.getMessage() == null ? "" : ": " + t.getMessage()));
            finishExtraction(links.size(), false, new ArrayList<>());
            return;
        }
        // Built on the main thread so a stop pressed right after start is seen.
        extractor = instance;
        worker = new Thread(() -> runExtraction(links, root, instance));
        worker.start();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_STORAGE || !pendingStart) {
            return;
        }
        pendingStart = false;
        boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (!granted) {
            postLog("未授予存储权限, 图片仍会保存到应用私有目录");
        }
        startExtraction();
    }

    private void runExtraction(List<String> links, File root, Extractor instance) {
        int fail = 0;
        boolean cancelled = false;
        List<String> pdfPaths = new ArrayList<>();
        List<PendingPush> pushes = new ArrayList<>();

        if (isStopRequested(instance)) {
            postLog("[停止] 任务已停止");
            handler.post(() -> finishExtraction(0, true, new ArrayList<>()));
            return;
        }

        for (int index = 0; index < links.size(); index++) {
            if (isStopRequested(instance) || worker == null
                    || Thread.currentThread().isInterrupted()) {
                cancelled = true;
                postLog("[停止] 任务已停止");
                break;
            }
            String line = links.get(index);
            int current = index + 1;
            postStatus("正在处理 " + current + "/" + links.size());
            postProgress(index, links.size());
            postLog("---------- [" + current + "/" + links.size() + "] ----------");
            try {
                Extractor.Result result;
                String[] resolved = instance.resolvePublic(line, this::postLog);
                String awemeId = resolved[0];
                String kind = resolved[1];
                if ("note".equals(kind)) {
                    try {
                        result = instance.fetchHttpPublic(line, awemeId, kind, this::postLog);
                        postLog("[HTTP] 图文数据: " + result.imageUrls.size() + " 张图片");
                    } catch (Exception httpError) {
                        if (isStopRequested(instance)) {
                            throw httpError;
                        }
                        postLog("[HTTP] " + httpError.getClass().getSimpleName() + ": "
                                + httpError.getMessage() + "，尝试 WebView");
                        WebViewFallback.Outcome wv = WebViewFallback.fetch(
                                this, awemeId, this::postLog, instance::isStopped);
                        if (wv.hasImages()) {
                            result = new Extractor.Result();
                            result.awemeId = awemeId;
                            result.kind = "note";
                            result.desc = wv.desc == null ? "" : wv.desc;
                            result.author = wv.author == null ? "" : wv.author;
                            result.sourceUrl = line;
                            result.imageUrls = new ArrayList<>(wv.images);
                            result.imageCandidates = new ArrayList<>();
                            for (String imageUrl : wv.images) {
                                List<String> one = new ArrayList<>();
                                one.add(imageUrl);
                                result.imageCandidates.add(one);
                                postLog("[WebView] 采纳图片: " + abbreviate(imageUrl, 80));
                            }
                        } else {
                            postLog(wv.error == null || wv.error.isEmpty()
                                    ? "[WebView] 未获取到图片" : "[WebView] " + wv.error);
                            throw httpError;
                        }
                    }
                } else {
                    result = instance.fetchHttpPublic(line, awemeId, kind, this::postLog);
                }
                Extractor.SavedResult saved = instance.saveResult(result, root, this::postLog);
                lastSaveDir = saved.saveDir;
                publishToGallery(saved.saveDir);
                File pdfFile = null;
                if ("note".equals(result.kind) && saved.allImagesSaved()
                        && !instance.isStopped()) {
                    pdfFile = buildAutoPdf(result, saved);
                    if (pdfFile != null) {
                        pdfPaths.add(pdfFile.getAbsolutePath());
                    }
                }
                if (settings.githubEnabled() && !isStopRequested(instance)) {
                    pushes.add(new PendingPush(saved.saveDir, result.awemeId, pdfFile));
                }
            } catch (InterruptedException e) {
                cancelled = true;
                postLog("[停止] 任务已停止");
                break;
            } catch (Exception e) {
                if (isStopRequested(instance)) {
                    cancelled = true;
                    postLog("[停止] 任务已停止");
                    break;
                }
                postLog("[失败] " + e.getClass().getSimpleName() + ": " + e.getMessage());
                fail++;
            }
        }

        postProgress(links.size(), links.size());
        final int finalFail = fail;
        final boolean finalCancelled = cancelled;
        final List<String> finalPdfPaths = pdfPaths;
        handler.post(() -> finishExtraction(finalFail, finalCancelled, finalPdfPaths));
        if (!finalCancelled) {
            autoPush(pushes);
        }
    }

    private boolean isStopRequested(Extractor instance) {
        return stopRequested || instance.isStopped();
    }

    /** Pushes the finished works to GitHub on a separate thread, after the UI reports done. */
    private void autoPush(final List<PendingPush> pushes) {
        if (pushes.isEmpty()) {
            return;
        }
        new Thread(() -> {
            String token = TokenStore.load(this);
            if (token == null) {
                postLog("[GitHub] 未配置令牌, 已跳过自动推送");
                return;
            }
            for (PendingPush push : pushes) {
                pushWorkToGitHub(token, push);
            }
        }, "github-auto-push").start();
    }

    private void pushWorkToGitHub(String token, PendingPush push) {
        List<File> files = new ArrayList<>();
        File[] children = push.dir.listFiles();
        if (children != null) {
            Arrays.sort(children, (a, b) -> a.getName().compareTo(b.getName()));
            Collections.addAll(files, children);
        }
        if (push.pdf != null && push.pdf.isFile()) {
            files.add(push.pdf);
        }
        String repo = settings.githubRepo();
        String branch = settings.githubBranch();
        String prefix = settings.githubPrefix();
        postLog("[GitHub] 正在推送 " + files.size() + " 个文件到 " + repo + " (" + branch + ")");
        GitHubPublisher.Result result = GitHubPublisher.pushWork(
                token, repo, branch, prefix, push.awemeId, files, null);
        if (result.ok) {
            String url = GitHubPublisher.commitUrl(repo, result.commitSha);
            postLog("[GitHub] 已推送 " + result.pushedFiles + " 个文件, 提交 "
                    + (url == null ? result.commitSha : url));
        } else {
            postLog("[GitHub] 推送失败: " + result.message);
        }
    }

    private String abbreviate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + " ...";
    }

    /**
     * Auto-merge all downloaded images of one successful note into a standalone PDF.
     * Runs on the extraction worker thread; a single failure never aborts the batch.
     */
    private File buildAutoPdf(Extractor.Result result, Extractor.SavedResult saved) {
        try {
            File dir = pdfDirectory();
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IOException("PDF 目录无法创建: " + dir.getAbsolutePath());
            }
            String baseName = "图文_" + Extractor.safeName(result.desc, 40) + "_" + result.awemeId;
            File output = uniquePdfFile(dir, baseName);
            postStatus("正在生成 PDF (" + saved.imageFiles.size() + " 页)");
            PdfExporter.exportFiles(this, saved.imageFiles, output, (current, total) ->
                    postStatus("正在生成 PDF " + current + "/" + total));
            postLog("PDF 完成 -> " + output.getAbsolutePath());
            return output;
        } catch (Throwable t) {
            String reason = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            postLog("[失败] 自动生成 PDF: " + reason);
            return null;
        }
    }

    private File uniquePdfFile(File dir, String baseName) {
        File candidate = new File(dir, baseName + ".pdf");
        int suffix = 2;
        while (candidate.exists()) {
            candidate = new File(dir, baseName + "_" + suffix + ".pdf");
            suffix++;
        }
        return candidate;
    }

    /** Copies images/video into Pictures/DouyinExtractor so the gallery can see them. */
    private void publishToGallery(File dir) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        int published = 0;
        String workId = GalleryExporter.workIdOf(dir);
        for (File file : files) {
            String name = file.getName().toLowerCase(Locale.ROOT);
            if (!name.endsWith(".jpg") && !name.endsWith(".png")
                    && !name.endsWith(".webp") && !name.endsWith(".mp4")) {
                continue;
            }
            Uri uri = GalleryExporter.publish(this, file, GALLERY_ALBUM, workId);
            if (uri != null) {
                synchronized (publishedUris) {
                    if (firstPublishedUri == null) {
                        firstPublishedUri = uri;
                        firstPublishedIsVideo = name.endsWith(".mp4");
                    }
                    publishedUris.add(uri);
                }
                published++;
            }
        }
        if (published > 0) {
            postLog("  已导出到手机相册: Pictures/" + GALLERY_ALBUM + " (" + published + " 个文件)");
        } else {
            postLog("  写入相册失败, 文件保留在: " + dir.getAbsolutePath());
        }
    }

    private void finishExtraction(int fail, boolean cancelled, List<String> pdfPaths) {
        List<String> paths = pdfPaths == null ? new ArrayList<>() : pdfPaths;
        String pdfPart = paths.isEmpty() ? "" : ", " + paths.size() + " 个 PDF";
        postProgress(100, 100);
        // Gallery, status and buttons are updated before anything can observe
        // the finished state, so the UI is consistent the moment it is reported.
        refreshGallery();

        if (cancelled) {
            setStatus((fail == 0 ? "已停止" : "已停止, " + fail + " 个失败") + pdfPart);
            setExtractionWorking(false);
            if (!paths.isEmpty()) {
                postLog("本次生成 " + paths.size() + " 个 PDF:");
                for (String path : paths) {
                    postLog("  " + path);
                }
            }
            return;
        }

        File saved = lastSaveDir;
        String location = saved == null ? "" : "\n保存位置: " + saved.getAbsolutePath();
        if (fail == 0) {
            setStatus("全部成功" + pdfPart);
            setExtractionWorking(false);
            AlertDialog.Builder builder = new AlertDialog.Builder(this)
                    .setTitle(R.string.app_name)
                    .setMessage(buildSummaryMessage(0, paths) + location)
                    .setPositiveButton(android.R.string.ok, null);
            if (hasPublishedMedia()) {
                builder.setNeutralButton("查看图片", (dialog, which) -> openFirstResult());
            }
            builder.show();
        } else {
            setStatus("结束, " + fail + " 个失败" + pdfPart);
            setExtractionWorking(false);
            new AlertDialog.Builder(this)
                    .setTitle(R.string.app_name)
                    .setMessage("任务结束, " + fail + " 个链接失败, 请查看日志" + location)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }
    }

    private String buildSummaryMessage(int fail, List<String> pdfPaths) {
        StringBuilder sb = new StringBuilder();
        if (fail == 0) {
            sb.append("全部链接提取完成!");
        } else {
            sb.append("任务结束, ").append(fail).append(" 个链接失败, 请查看日志");
        }
        if (pdfPaths.isEmpty()) {
            sb.append("\n本次未生成 PDF");
        } else {
            sb.append("\n本次生成 ").append(pdfPaths.size()).append(" 个 PDF");
            int show = Math.min(3, pdfPaths.size());
            for (int i = 0; i < show; i++) {
                sb.append("\n").append(pdfPaths.get(i));
            }
            if (pdfPaths.size() > 3) {
                sb.append("\n... 其余 ").append(pdfPaths.size() - 3).append(" 个见日志");
            }
        }
        return sb.toString();
    }

    @Override
    protected void onDestroy() {
        WebViewFallback.cancelActive();
        super.onDestroy();
    }

    private boolean hasPublishedMedia() {
        synchronized (publishedUris) {
            return !publishedUris.isEmpty();
        }
    }

    private void openFirstResult() {
        Uri uri = firstPublishedUri;
        if (uri == null) {
            return;
        }
        String type = firstPublishedIsVideo ? "video/*" : "image/*";
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, type);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开图片: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void stopExtraction() {
        stopRequested = true;
        Extractor running = extractor;
        if (running != null) {
            running.stop();
        }
        postLog("收到停止指令, 等待当前操作结束...");
        stopButton.setText(R.string.stopping);
        stopButton.setEnabled(false);
    }

    private void setExtractionWorking(boolean working) {
        extractButton.setVisibility(working ? View.GONE : View.VISIBLE);
        extractButton.setEnabled(!working);
        stopButton.setVisibility(working ? View.VISIBLE : View.GONE);
        stopButton.setEnabled(working);
        stopButton.setText(R.string.stop);
        linksInput.setEnabled(!working);
        cookieInput.setEnabled(!working);
        downloadVideo.setEnabled(!working);
        pasteButton.setEnabled(!working);
        clearInputButton.setEnabled(!working);
    }

    private void openImagePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        pendingImages = new ArrayList<>();
        try {
            startActivityForResult(intent, REQUEST_PDF_IMAGES);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开图片选择器: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_PDF_IMAGES || resultCode != RESULT_OK || data == null) {
            return;
        }

        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                uris.add(data.getClipData().getItemAt(i).getUri());
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        pendingImages = uris;
        if (uris.isEmpty()) {
            Toast.makeText(this, "没有选择图片", Toast.LENGTH_SHORT).show();
            return;
        }
        exportSelectedImages(uris);
    }

    private void exportSelectedImages(List<Uri> uris) {
        File dir = pdfDirectory();
        if (!dir.exists() && !dir.mkdirs()) {
            Toast.makeText(this, "PDF 目录无法创建", Toast.LENGTH_SHORT).show();
            return;
        }
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
                .format(new Date());
        File output = new File(dir, "图片合集_" + stamp + ".pdf");

        pdfButton.setEnabled(false);
        postProgress(0, 100);
        Thread pdfWorker = new Thread(() -> {
            try {
                postStatus("正在转换 " + uris.size() + " 张图片");
                postLog("开始图片转 PDF, 共 " + uris.size() + " 张");
                PdfExporter.export(this, uris, output, (current, total) ->
                        postProgress(current, total));
                postLog("PDF 完成 -> " + output.getAbsolutePath());
                handler.post(() -> {
                    pdfButton.setEnabled(true);
                    postProgress(100, 100);
                    postStatus("PDF 转换完成");
                    new AlertDialog.Builder(this)
                            .setTitle(R.string.app_name)
                            .setMessage("PDF 已保存:\n" + output.getAbsolutePath())
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                });
            } catch (Exception e) {
                postLog("[失败] 图片转 PDF: " + e.getMessage());
                handler.post(() -> {
                    pdfButton.setEnabled(true);
                    postStatus("PDF 转换失败");
                    new AlertDialog.Builder(this)
                            .setTitle(R.string.app_name)
                            .setMessage("图片转 PDF 失败:\n" + e.getMessage())
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                });
            }
        });
        pdfWorker.start();
    }

    private void postLog(String message) {
        handler.post(() -> logView.append(message + "\n"));
    }

    private void postStatus(String status) {
        handler.post(() -> setStatus(status));
    }

    /** Main thread only. */
    private void setStatus(String status) {
        statusView.setText(status);
        int color = status.contains("失败")
                ? R.color.danger
                : (status.contains("成功") || status.contains("完成"))
                ? R.color.accent
                : R.color.muted;
        statusView.setTextColor(getColor(color));
    }

    private void postProgress(int current, int total) {
        int percent = total == 0 ? 0 : (int) Math.round(current * 100.0 / total);
        handler.post(() -> {
            progress.setProgress(percent);
            progressPercent.setText(String.format(Locale.ROOT, "%d%%", percent));
        });
    }
}
