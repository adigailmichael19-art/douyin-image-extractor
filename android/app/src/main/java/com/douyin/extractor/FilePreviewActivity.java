package com.douyin.extractor;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 1.12 实时预览文件：
 * - PDF：PdfRenderer 逐页渲染成图片（最多 30 页），不是简单抽取文字；
 * - 图片：原生 Bitmap 预览；
 * - TXT / Markdown / HTML / Office / CSV：离线生成安全 HTML（禁用 JS）交给 WebView 排版显示；
 * - 本地文件每 1 秒检查一次修改时间/大小，文件被改写后自动重新加载预览。
 */
public class FilePreviewActivity extends Activity {
    static final String EXTRA_PATH = "preview_path";
    static final String EXTRA_URI = "preview_uri";
    static final String EXTRA_NAME = "preview_name";
    static final String EXTRA_PICK = "preview_pick";
    private static final int REQUEST_PICK = 5101;
    private static final int MAX_PDF_PAGES = 30;

    private static final int COLOR_BG = 0xFFF2F5F9;
    private static final int COLOR_CARD = 0xFFFFFFFF;
    private static final int COLOR_INK = 0xFF0F172A;
    private static final int COLOR_MUTED = 0xFF64748B;
    private static final int COLOR_PRIMARY = 0xFF2563EB;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView titleView;
    private TextView statusView;
    private TextView refreshToggle;
    private WebView webView;
    private ScrollView pageScroll;
    private LinearLayout pageList;
    private ScrollView imageScroll;
    private ImageView imageView;
    private TextView messageView;

    private File currentFile;
    private Uri sourceUri;
    private String displayName = "";
    private boolean autoRefresh = true;
    private boolean canAutoRefresh = true;
    private boolean loading;
    private int loadGeneration;
    private long lastModified;
    private long lastLength;
    private Bitmap imageBitmap;
    private final List<Bitmap> pdfBitmaps = new ArrayList<>();
    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            if (!autoRefresh || loading || currentFile == null) {
                schedulePoll();
                return;
            }
            if (currentFile.isFile()) {
                long modified = currentFile.lastModified();
                long length = currentFile.length();
                if (modified != lastModified || length != lastLength) {
                    loadCurrent(false);
                }
            }
            schedulePoll();
        }
    };

    static void openLocal(Activity from, File file) {
        if (from == null || file == null) return;
        Intent intent = new Intent(from, FilePreviewActivity.class);
        intent.putExtra(EXTRA_PATH, file.getAbsolutePath());
        from.startActivity(intent);
    }

    static void openUri(Activity from, Uri uri, String name) {
        if (from == null || uri == null) return;
        Intent intent = new Intent(from, FilePreviewActivity.class);
        intent.putExtra(EXTRA_URI, uri.toString());
        intent.putExtra(EXTRA_NAME, name == null ? "" : name);
        from.startActivity(intent);
    }

    static void openPicker(Activity from) {
        if (from == null) return;
        Intent intent = new Intent(from, FilePreviewActivity.class);
        intent.putExtra(EXTRA_PICK, true);
        from.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        if (getIntent() != null && getIntent().getBooleanExtra(EXTRA_PICK, false)) {
            launchPicker();
            return;
        }
        handleIntent(getIntent());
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

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COLOR_BG);
        root.setFitsSystemWindows(true);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(10), dp(8), dp(10), dp(8));
        toolbar.setBackgroundColor(0xFF0F2322);

        Button back = new Button(this);
        back.setText("← 返回");
        back.setAllCaps(false);
        back.setTextSize(12.5f);
        back.setTextColor(Color.WHITE);
        back.setBackground(rounded(0x33FFFFFF, 12f));
        back.setPadding(dp(8), 0, dp(8), 0);
        back.setMinWidth(0);
        back.setMinimumWidth(0);
        back.setMinHeight(dp(40));
        back.setMinimumHeight(dp(40));
        back.setIncludeFontPadding(false);
        back.setOnClickListener(v -> finish());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(74), dp(40)));

        titleView = new TextView(this);
        titleView.setText("实时预览");
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(15.5f);
        titleView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        titleView.setPadding(dp(10), 0, dp(6), 0);
        toolbar.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button refresh = new Button(this);
        refresh.setText("刷新");
        refresh.setAllCaps(false);
        refresh.setTextSize(12.5f);
        refresh.setTextColor(0xFFFFFFFF);
        refresh.setBackground(rounded(0xFF2563EB, 12f));
        refresh.setPadding(dp(12), 0, dp(12), 0);
        refresh.setMinWidth(0);
        refresh.setMinimumWidth(0);
        refresh.setMinHeight(dp(40));
        refresh.setMinimumHeight(dp(40));
        refresh.setIncludeFontPadding(false);
        refresh.setOnClickListener(v -> loadCurrent(true));
        toolbar.addView(refresh, new LinearLayout.LayoutParams(dp(62), dp(40)));
        root.addView(toolbar);

        LinearLayout infoBar = new LinearLayout(this);
        infoBar.setOrientation(LinearLayout.HORIZONTAL);
        infoBar.setGravity(Gravity.CENTER_VERTICAL);
        infoBar.setBackgroundColor(0xFFEAF1FF);
        infoBar.setPadding(dp(12), dp(6), dp(10), dp(6));
        statusView = new TextView(this);
        statusView.setText("正在准备预览…");
        statusView.setTextColor(0xFF1D4ED8);
        statusView.setTextSize(11.5f);
        statusView.setSingleLine(true);
        statusView.setEllipsize(TextUtils.TruncateAt.END);
        infoBar.addView(statusView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        refreshToggle = new TextView(this);
        refreshToggle.setText("实时刷新：开");
        refreshToggle.setTextColor(COLOR_PRIMARY);
        refreshToggle.setTextSize(11.5f);
        refreshToggle.setPadding(dp(8), dp(4), dp(4), dp(4));
        refreshToggle.setOnClickListener(v -> toggleAutoRefresh());
        infoBar.addView(refreshToggle);
        root.addView(infoBar);

        FrameLayout host = new FrameLayout(this);
        host.setBackgroundColor(COLOR_CARD);
        LinearLayout.LayoutParams hostLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        hostLp.setMargins(dp(10), dp(8), dp(10), dp(10));
        root.addView(host, hostLp);

        pageScroll = new ScrollView(this);
        pageScroll.setVisibility(View.GONE);
        pageScroll.setFillViewport(true);
        pageList = new LinearLayout(this);
        pageList.setOrientation(LinearLayout.VERTICAL);
        pageList.setPadding(dp(8), dp(8), dp(8), dp(8));
        pageScroll.addView(pageList);
        host.addView(pageScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        imageScroll = new ScrollView(this);
        imageScroll.setVisibility(View.GONE);
        imageScroll.setFillViewport(true);
        imageView = new ImageView(this);
        imageView.setAdjustViewBounds(true);
        imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imageView.setBackgroundColor(Color.WHITE);
        imageScroll.addView(imageView, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        host.addView(imageScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        webView = new WebView(this);
        webView.setVisibility(View.GONE);
        webView.setBackgroundColor(Color.WHITE);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(false);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setSupportZoom(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        host.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        messageView = new TextView(this);
        messageView.setTextColor(COLOR_MUTED);
        messageView.setTextSize(14f);
        messageView.setGravity(Gravity.CENTER);
        messageView.setPadding(dp(24), dp(24), dp(24), dp(24));
        messageView.setVisibility(View.GONE);
        host.addView(messageView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) {
            launchPicker();
            return;
        }
        String path = intent.getStringExtra(EXTRA_PATH);
        if (path != null && !path.isEmpty()) {
            File file = new File(path);
            if (!file.isFile()) {
                showMessage("文件不存在或已被移除\n" + file.getAbsolutePath());
                return;
            }
            sourceUri = null;
            canAutoRefresh = true;
            autoRefresh = true;
            updateRefreshToggle();
            loadFile(file, file.getName());
            return;
        }
        String uriText = intent.getStringExtra(EXTRA_URI);
        if (uriText != null && !uriText.isEmpty()) {
            sourceUri = Uri.parse(uriText);
            String name = intent.getStringExtra(EXTRA_NAME);
            loadContentUri(sourceUri, name);
            return;
        }
        setStatus("请选择要实时预览的文件…");
        launchPicker();
    }

    private void launchPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                "text/plain", "text/markdown", "text/html", "text/csv",
                "image/jpeg", "image/png", "image/webp", "image/bmp", "image/gif"
        });
        try {
            startActivityForResult(intent, REQUEST_PICK);
        } catch (RuntimeException e) {
            showMessage("无法打开系统文件选择器：" + e.getMessage());
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_PICK) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            if (currentFile == null) {
                finish();
            }
            return;
        }
        Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (RuntimeException ignored) {
            // 一次性授权也足够本次预览。
        }
        loadContentUri(uri, displayNameFor(uri));
    }

    private String displayNameFor(Uri uri) {
        String name = "";
        try (android.database.Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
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
        if (name.isEmpty() && uri.getLastPathSegment() != null) {
            name = uri.getLastPathSegment().replace('/', '_');
        }
        if (name.isEmpty()) name = "preview_file";
        return PdfTools.sanitize(name);
    }

    private void loadContentUri(final Uri uri, final String name) {
        sourceUri = uri;
        canAutoRefresh = false;
        autoRefresh = false;
        updateRefreshToggle();
        setStatus("正在读取文件…");
        titleView.setText(name == null || name.isEmpty() ? "实时预览" : name);
        displayName = name == null ? "" : name;
        new Thread(() -> {
            try {
                File cache = copyUriToCache(uri, displayName);
                postUi(() -> loadFile(cache, cache.getName()));
            } catch (final Exception e) {
                postUi(() -> showMessage("读取文件失败：" + e.getMessage()));
            }
        }, "preview-copy").start();
    }

    private File copyUriToCache(Uri uri, String name) throws Exception {
        File dir = new File(getCacheDir(), "preview");
        if (!dir.exists() && !dir.mkdirs()) throw new java.io.IOException("无法创建预览缓存目录");
        String safe = PdfTools.sanitize(name == null || name.isEmpty() ? "preview_file" : name);
        if (!safe.contains(".")) {
            String mime = getContentResolver().getType(uri);
            if ("application/pdf".equals(mime)) safe += ".pdf";
            else if ("application/vnd.openxmlformats-officedocument.wordprocessingml.document".equals(mime)) safe += ".docx";
            else if ("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet".equals(mime)) safe += ".xlsx";
            else if ("application/vnd.openxmlformats-officedocument.presentationml.presentation".equals(mime)) safe += ".pptx";
            else if ("text/markdown".equals(mime)) safe += ".md";
            else if ("text/html".equals(mime)) safe += ".html";
            else if ("text/csv".equals(mime)) safe += ".csv";
            else if ("image/png".equals(mime)) safe += ".png";
            else if ("image/webp".equals(mime)) safe += ".webp";
            else if ("image/gif".equals(mime)) safe += ".gif";
            else if ("image/bmp".equals(mime)) safe += ".bmp";
            else if ("image/jpeg".equals(mime)) safe += ".jpg";
            else if ("text/plain".equals(mime)) safe += ".txt";
        }
        File out = new File(dir, System.currentTimeMillis() + "_" + safe);
        try (InputStream in = getContentResolver().openInputStream(uri);
             OutputStream os = new FileOutputStream(out)) {
            if (in == null) throw new java.io.IOException("无法打开所选文件");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) os.write(buffer, 0, read);
        }
        return out;
    }

    private void loadFile(File file, String name) {
        currentFile = file;
        displayName = name == null || name.isEmpty() ? file.getName() : name;
        titleView.setText(displayName);
        lastModified = file.lastModified();
        lastLength = file.length();
        loadCurrent(true);
    }

    private void loadCurrent(final boolean manual) {
        if (currentFile == null || !currentFile.isFile()) {
            showMessage("文件不存在或已被移除");
            return;
        }
        if (loading && !manual) return;
        final int generation = ++loadGeneration;
        loading = true;
        lastModified = currentFile.lastModified();
        lastLength = currentFile.length();
        if (manual) setStatus("正在加载预览…");
        final File file = currentFile;
        final FilePreviewRenderer.Kind kind = FilePreviewRenderer.kindFor(file.getName());
        new Thread(() -> {
            try {
                if (kind == FilePreviewRenderer.Kind.PDF) {
                    final List<Bitmap> pages = renderPdfPages(file);
                    postUi(() -> {
                        if (generation != loadGeneration) {
                            recycle(pages);
                            return;
                        }
                        showPdfPages(pages, kind);
                        loading = false;
                    });
                } else if (kind == FilePreviewRenderer.Kind.IMAGE) {
                    final Bitmap bitmap = decodeImage(file);
                    postUi(() -> {
                        if (generation != loadGeneration) {
                            if (bitmap != null) bitmap.recycle();
                            return;
                        }
                        showImage(bitmap, kind);
                        loading = false;
                    });
                } else if (kind == FilePreviewRenderer.Kind.UNKNOWN) {
                    final String msg = "暂不支持预览此文件类型\n支持 PDF、图片、TXT / Markdown / HTML、DOCX / XLSX / PPTX、CSV";
                    postUi(() -> {
                        if (generation != loadGeneration) return;
                        loading = false;
                        showMessage(msg);
                    });
                } else {
                    String content;
                    if (kind == FilePreviewRenderer.Kind.OFFICE_WORD
                            || kind == FilePreviewRenderer.Kind.OFFICE_SHEET
                            || kind == FilePreviewRenderer.Kind.OFFICE_SLIDES) {
                        content = OfficeDocumentToolkit.extractText(file);
                    } else {
                        content = OfficeDocumentToolkit.readUtf8(file);
                    }
                    final String html = FilePreviewRenderer.buildHtml(displayName, kind, content);
                    postUi(() -> {
                        if (generation != loadGeneration) return;
                        showHtml(html, kind);
                        loading = false;
                    });
                }
            } catch (final Throwable t) {
                final String reason = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                postUi(() -> {
                    if (generation != loadGeneration) return;
                    loading = false;
                    showMessage("预览失败：" + reason);
                });
            }
        }, "preview-render").start();
    }

    private List<Bitmap> renderPdfPages(File file) throws Exception {
        List<Bitmap> pages = new ArrayList<>();
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(pfd)) {
            int count = Math.min(renderer.getPageCount(), MAX_PDF_PAGES);
            int width = Math.min(1080, Math.max(720,
                    getResources().getDisplayMetrics().widthPixels - dp(32)));
            Paint paint = new Paint();
            for (int i = 0; i < count; i++) {
                try (PdfRenderer.Page page = renderer.openPage(i)) {
                    float ratio = page.getWidth() <= 0 ? 1.414f
                            : (float) page.getHeight() / (float) page.getWidth();
                    int height = Math.max(1, Math.round(width * ratio));
                    Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                    Canvas canvas = new Canvas(bitmap);
                    canvas.drawColor(Color.WHITE);
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    pages.add(bitmap);
                }
            }
            return pages;
        }
    }

    private Bitmap decodeImage(File file) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
        int sample = 1;
        while (maxDim / sample > 1800) sample *= 2;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
    }

    private void showPdfPages(final List<Bitmap> pages, FilePreviewRenderer.Kind kind) {
        recyclePdfBitmaps();
        pdfBitmaps.addAll(pages);
        pageList.removeAllViews();
        showOnly(pageScroll);
        if (pages.isEmpty()) {
            showMessage("PDF 没有可显示的页面");
            return;
        }
        for (int i = 0; i < pages.size(); i++) {
            TextView label = new TextView(this);
            label.setText("第 " + (i + 1) + " 页");
            label.setTextColor(COLOR_MUTED);
            label.setTextSize(11.5f);
            label.setGravity(Gravity.CENTER);
            label.setPadding(0, dp(8), 0, dp(4));
            pageList.addView(label);
            ImageView iv = new ImageView(this);
            iv.setAdjustViewBounds(true);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setImageBitmap(pages.get(i));
            iv.setBackgroundColor(Color.WHITE);
            iv.setElevation(dp(1));
            pageList.addView(iv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        String extra = pages.size() >= MAX_PDF_PAGES ? "（仅预览前 " + MAX_PDF_PAGES + " 页）" : "";
        setUpdatedStatus(FilePreviewRenderer.labelFor(kind) + extra);
    }

    private void showImage(Bitmap bitmap, FilePreviewRenderer.Kind kind) {
        if (imageBitmap != null && imageBitmap != bitmap) imageBitmap.recycle();
        imageBitmap = bitmap;
        imageView.setImageBitmap(bitmap);
        showOnly(imageScroll);
        if (bitmap == null) {
            showMessage("图片解码失败");
            return;
        }
        setUpdatedStatus(FilePreviewRenderer.labelFor(kind));
    }

    private void showHtml(String html, FilePreviewRenderer.Kind kind) {
        showOnly(webView);
        webView.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
        setUpdatedStatus(FilePreviewRenderer.labelFor(kind));
    }

    private void showOnly(View visible) {
        pageScroll.setVisibility(visible == pageScroll ? View.VISIBLE : View.GONE);
        imageScroll.setVisibility(visible == imageScroll ? View.VISIBLE : View.GONE);
        webView.setVisibility(visible == webView ? View.VISIBLE : View.GONE);
        messageView.setVisibility(visible == messageView ? View.VISIBLE : View.GONE);
    }

    private void showMessage(String message) {
        loading = false;
        setStatus("无法预览");
        titleView.setText(displayName.isEmpty() ? "实时预览" : displayName);
        messageView.setText(message);
        showOnly(messageView);
    }

    private void setUpdatedStatus(String label) {
        String time = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
        String suffix = canAutoRefresh && autoRefresh ? " · 实时刷新中" : " · 手动刷新";
        setStatus("已更新 " + time + " · " + label + suffix);
    }

    private void setStatus(String text) {
        if (statusView != null) statusView.setText(text);
    }

    private void toggleAutoRefresh() {
        if (!canAutoRefresh) {
            Toast.makeText(this, "内容 URI 不支持自动刷新，请刷新或使用本地文件", Toast.LENGTH_SHORT).show();
            return;
        }
        autoRefresh = !autoRefresh;
        updateRefreshToggle();
        if (autoRefresh) {
            handler.removeCallbacks(pollTask);
            handler.post(pollTask);
            if (currentFile != null && currentFile.isFile()) {
                loadCurrent(true);
            }
        } else {
            handler.removeCallbacks(pollTask);
            setStatus("实时刷新已关闭 · 点按「刷新」手动更新");
        }
    }

    private void updateRefreshToggle() {
        if (refreshToggle == null) return;
        refreshToggle.setText(canAutoRefresh
                ? (autoRefresh ? "实时刷新：开" : "实时刷新：关")
                : "实时刷新：仅本地文件");
        refreshToggle.setAlpha(canAutoRefresh ? 1f : 0.55f);
    }

    private void schedulePoll() {
        handler.removeCallbacks(pollTask);
        if (autoRefresh && canAutoRefresh && !isFinishing() && !isDestroyed()) {
            handler.postDelayed(pollTask, 1000L);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (autoRefresh && canAutoRefresh && currentFile != null && currentFile.isFile()) {
            schedulePoll();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(pollTask);
    }

    private void postUi(Runnable action) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            action.run();
        });
    }

    private void recyclePdfBitmaps() {
        for (Bitmap bitmap : pdfBitmaps) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        }
        pdfBitmaps.clear();
    }

    private void recycle(List<Bitmap> bitmaps) {
        if (bitmaps == null) return;
        for (Bitmap bitmap : bitmaps) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(pollTask);
        if (webView != null) {
            webView.stopLoading();
            ViewGroup parent = (ViewGroup) webView.getParent();
            if (parent != null) parent.removeView(webView);
            webView.destroy();
            webView = null;
        }
        recyclePdfBitmaps();
        if (imageBitmap != null && !imageBitmap.isRecycled()) {
            imageBitmap.recycle();
        }
        imageBitmap = null;
    }

    // Test accessors
    File currentFile() {
        return currentFile;
    }

    boolean isAutoRefresh() {
        return autoRefresh;
    }

    WebView webView() {
        return webView;
    }

    ScrollView pageScroll() {
        return pageScroll;
    }
}
