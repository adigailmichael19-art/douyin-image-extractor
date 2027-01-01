package com.douyin.extractor;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.GeolocationPermissions;
import android.webkit.PermissionRequest;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 1.12 内置浏览器：完整应用内浏览体验（地址栏 / 前进后退 / 刷新 / 起始页 / 下载 / 错误页）。
 * 渲染内核为系统 Android System WebView（Chromium），不跳出应用，不引入额外 100MB 内核包。
 */
public class BrowserActivity extends Activity {

    public static final String EXTRA_URL = "browser_url";
    private static final int COLOR_WORLD = 0xFF0F2322;
    private static final int COLOR_BG = 0xFFF4F7FB;
    private static final int COLOR_INK = 0xFF0F172A;
    private static final int COLOR_MUTED = 0xFF64748B;
    private static final int COLOR_PRIMARY = 0xFF2563EB;

    private WebView webView;
    private EditText addressBar;
    private ProgressBar progressBar;
    private TextView titleView;
    private TextView backNav;
    private TextView forwardNav;
    private TextView kernelView;
    private String lastRequestedUrl;
    private int lastProgress;

    public static void open(Context from, String url) {
        if (from == null) return;
        Intent intent = new Intent(from, BrowserActivity.class);
        if (url != null && !url.trim().isEmpty()) intent.putExtra(EXTRA_URL, url.trim());
        if (!(from instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        from.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        String startUrl = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_URL);
        openTarget(startUrl);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null) openTarget(intent.getStringExtra(EXTRA_URL));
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

    private GradientDrawable roundedStroke(int fill, float radiusDp, int stroke, float strokeDp) {
        GradientDrawable bg = rounded(fill, radiusDp);
        bg.setStroke(dp(strokeDp), stroke);
        return bg;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COLOR_BG);
        root.setFitsSystemWindows(true);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(COLOR_WORLD);
        header.setPadding(dp(10), dp(8), dp(10), dp(10));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView close = new TextView(this);
        close.setText("←");
        close.setTextSize(22f);
        close.setTextColor(Color.WHITE);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("关闭浏览器");
        close.setOnClickListener(v -> finish());
        topRow.addView(close, new LinearLayout.LayoutParams(dp(36), dp(40)));

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setPadding(dp(4), 0, 0, 0);
        titleView = new TextView(this);
        titleView.setText("内置浏览器");
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(15.5f);
        titleView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleView.setSingleLine(true);
        titleBox.addView(titleView);
        kernelView = new TextView(this);
        kernelView.setText(BrowserEngine.kernelLabel(this));
        kernelView.setTextColor(0xFF94A7A3);
        kernelView.setTextSize(10.5f);
        kernelView.setSingleLine(true);
        kernelView.setEllipsize(TextUtils.TruncateAt.END);
        titleBox.addView(kernelView);
        topRow.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView external = new TextView(this);
        external.setText("外部打开");
        external.setTextSize(11.5f);
        external.setTextColor(0xFFE2E8F0);
        external.setGravity(Gravity.CENTER);
        external.setPadding(dp(8), dp(4), dp(4), dp(4));
        external.setOnClickListener(v -> openExternal(currentUrl()));
        topRow.addView(external, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
        header.addView(topRow);

        LinearLayout addressRow = new LinearLayout(this);
        addressRow.setOrientation(LinearLayout.HORIZONTAL);
        addressRow.setGravity(Gravity.CENTER_VERTICAL);
        addressRow.setPadding(0, dp(2), 0, 0);
        addressBar = new EditText(this);
        addressBar.setSingleLine(true);
        addressBar.setTextSize(13.5f);
        addressBar.setTextColor(COLOR_INK);
        addressBar.setHintTextColor(0xFF94A3B8);
        addressBar.setHint("输入网址或搜索词");
        addressBar.setBackground(rounded(0xFFFFFFFF, 12f));
        addressBar.setPadding(dp(12), 0, dp(10), 0);
        addressBar.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        addressBar.setImeOptions(EditorInfo.IME_ACTION_GO);
        addressBar.setSelectAllOnFocus(false);
        addressBar.setOnEditorActionListener((v, actionId, event) -> {
            boolean enter = actionId == EditorInfo.IME_ACTION_GO
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_UP);
            if (enter) {
                submitAddress();
                return true;
            }
            return false;
        });
        addressRow.addView(addressBar, new LinearLayout.LayoutParams(
                0, dp(42), 1f));
        TextView go = new TextView(this);
        go.setText("前往");
        go.setTextSize(13f);
        go.setTextColor(Color.WHITE);
        go.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        go.setGravity(Gravity.CENTER);
        go.setBackground(rounded(0xFFFE2C55, 12f));
        go.setPadding(dp(12), 0, dp(12), 0);
        go.setOnClickListener(v -> submitAddress());
        LinearLayout.LayoutParams goLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
        goLp.leftMargin = dp(8);
        addressRow.addView(go, goLp);
        header.addView(addressRow);
        root.addView(header);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFFFE2C55));
        progressBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x00000000));
        progressBar.setVisibility(View.GONE);
        root.addView(progressBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        FrameLayout content = new FrameLayout(this);
        content.setBackgroundColor(Color.WHITE);
        webView = BrowserEngine.createWebView(this);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleNavigation(request == null || request.getUrl() == null
                        ? null : request.getUrl().toString());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleNavigation(url);
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                addressBar.setText(BrowserUrl.displayAddress(url));
                setProgressVisible(true, 5);
                updateNav();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (url != null && !url.equals("about:blank")) {
                    addressBar.setText(BrowserUrl.displayAddress(url));
                }
                setProgressVisible(false, 0);
                updateNav();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request != null && !request.isForMainFrame()) return;
                String description = error == null || error.getDescription() == null
                        ? "网络请求失败" : error.getDescription().toString();
                String failed = request != null && request.getUrl() != null
                        ? request.getUrl().toString() : currentUrl();
                showErrorPage(description, failed);
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                lastProgress = newProgress;
                if (newProgress >= 100) {
                    setProgressVisible(false, 0);
                } else {
                    setProgressVisible(true, newProgress);
                }
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                if (title != null && !title.trim().isEmpty() && !title.equalsIgnoreCase("about:blank")) {
                    titleView.setText(title.trim());
                } else {
                    titleView.setText("内置浏览器");
                }
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                // 默认拒绝摄像头/麦克风等敏感权限，避免网页静默索取。
                if (request != null) request.deny();
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin,
                                                           GeolocationPermissions.Callback callback) {
                if (callback != null) callback.invoke(origin, false, false);
            }
        });
        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                        String mimetype, long contentLength) {
                startDownload(url, contentDisposition, mimetype);
            }
        });
        content.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackgroundColor(Color.WHITE);
        navBar.setPadding(dp(4), dp(4), dp(4), dp(4));
        navBar.setElevation(dp(6));
        backNav = navButton("后退", v -> {
            if (webView.canGoBack()) webView.goBack();
        });
        forwardNav = navButton("前进", v -> {
            if (webView.canGoForward()) webView.goForward();
        });
        navBar.addView(backNav, navLp());
        navBar.addView(forwardNav, navLp());
        navBar.addView(navButton("刷新", v -> reload()), navLp());
        navBar.addView(navButton("主页", v -> loadHome()), navLp());
        navBar.addView(navButton("下载", v -> openDownloads()), navLp());
        root.addView(navBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
    }

    private LinearLayout.LayoutParams navLp() {
        return new LinearLayout.LayoutParams(0, dp(40), 1f);
    }

    private TextView navButton(String label, View.OnClickListener click) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(12f);
        tv.setTextColor(COLOR_INK);
        tv.setGravity(Gravity.CENTER);
        tv.setClickable(true);
        tv.setFocusable(true);
        tv.setBackground(rounded(0xFFF1F5F9, 10f));
        tv.setOnClickListener(click);
        LinearLayout.LayoutParams lp = navLp();
        lp.setMargins(dp(3), 0, dp(3), 0);
        tv.setLayoutParams(lp);
        return tv;
    }

    private void submitAddress() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(addressBar.getWindowToken(), 0);
        String normalized = BrowserUrl.normalizeInput(addressBar.getText().toString());
        if (normalized == null) {
            Toast.makeText(this, "不支持的地址协议", Toast.LENGTH_SHORT).show();
            return;
        }
        if (normalized.isEmpty()) {
            loadHome();
        } else {
            loadUrl(normalized);
        }
    }

    private void openTarget(String url) {
        if (url == null || url.trim().isEmpty()) {
            loadHome();
            return;
        }
        String normalized = BrowserUrl.normalizeInput(url);
        if (normalized == null) {
            Toast.makeText(this, "不支持的地址协议", Toast.LENGTH_SHORT).show();
            loadHome();
        } else if (normalized.isEmpty()) {
            loadHome();
        } else {
            loadUrl(normalized);
        }
    }

    private void loadUrl(String url) {
        if (!BrowserUrl.isWebUrl(url)) {
            openExternal(url);
            return;
        }
        titleView.setText("内置浏览器");
        lastRequestedUrl = url;
        webView.stopLoading();
        webView.loadUrl(url);
    }

    private void loadHome() {
        lastRequestedUrl = null;
        webView.stopLoading();
        titleView.setText("内置浏览器");
        addressBar.setText("");
        webView.loadDataWithBaseURL(null, BrowserUrl.homePageHtml(), "text/html", "utf-8", null);
        setProgressVisible(false, 0);
    }

    private void reload() {
        String current = currentUrl();
        if (current != null && !current.isEmpty() && !current.equals("about:blank")) {
            webView.reload();
        } else if (lastRequestedUrl != null && BrowserUrl.isWebUrl(lastRequestedUrl)) {
            // 错误页是用 loadData 渲染的，getUrl() 会变成 about:blank，这里重试原地址。
            loadUrl(lastRequestedUrl);
        } else {
            loadHome();
        }
    }

    private String currentUrl() {
        if (webView == null) return null;
        String url = webView.getUrl();
        if (url == null || url.equals("about:blank")) return null;
        return url;
    }

    private boolean handleNavigation(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase(java.util.Locale.ROOT);
        if (BrowserUrl.isWebUrl(url)) {
            return false;
        }
        if (lower.startsWith("mailto:") || lower.startsWith("tel:") || lower.startsWith("intent:")) {
            openExternal(url);
        } else {
            Toast.makeText(this, "已拦截不支持的链接协议", Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    private void openExternal(String url) {
        if ((url == null || url.trim().isEmpty()) && lastRequestedUrl != null) {
            url = lastRequestedUrl;
        }
        if (url == null || url.trim().isEmpty()) {
            Toast.makeText(this, "当前没有可打开的网页", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(intent);
        } catch (RuntimeException e) {
            Toast.makeText(this, "没有可处理该链接的应用", Toast.LENGTH_SHORT).show();
        }
    }

    private void startDownload(String url, String contentDisposition, String mimetype) {
        if (!BrowserUrl.isHttpUrl(url)) {
            Toast.makeText(this, "仅支持下载 http/https 文件", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            String fileName = URLUtil.guessFileName(url, contentDisposition, mimetype);
            if (fileName == null || fileName.trim().isEmpty()) fileName = "download.bin";
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            String cookies = CookieManager.getInstance().getCookie(url);
            if (cookies != null && !cookies.isEmpty()) request.addRequestHeader("cookie", cookies);
            String ua = webView.getSettings().getUserAgentString();
            if (ua != null) request.addRequestHeader("User-Agent", ua);
            if (mimetype != null && !mimetype.isEmpty()) request.setMimeType(mimetype);
            request.setTitle(fileName);
            request.setDescription("Omni 内置浏览器下载");
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, fileName);
            DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            if (manager == null) {
                Toast.makeText(this, "下载服务不可用", Toast.LENGTH_SHORT).show();
                return;
            }
            manager.enqueue(request);
            Toast.makeText(this, "已加入下载：" + fileName, Toast.LENGTH_SHORT).show();
        } catch (RuntimeException e) {
            Toast.makeText(this, "下载失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void openDownloads() {
        try {
            startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));
        } catch (RuntimeException e) {
            Toast.makeText(this, "当前设备没有下载管理界面", Toast.LENGTH_SHORT).show();
        }
    }

    private void showErrorPage(String description, String failedUrl) {
        setProgressVisible(false, 0);
        String safeReason = RichTextMarkup.escapeHtml(description);
        String safeUrl = RichTextMarkup.escapeHtml(failedUrl == null ? "" : failedUrl);
        String html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<style>body{margin:0;padding:40px 24px;background:#f8fafc;color:#0f172a;"
                + "font-family:-apple-system,'PingFang SC',sans-serif;text-align:center}"
                + "h1{font-size:20px;margin:0 0 10px}p{font-size:13px;color:#64748b;line-height:1.7}"
                + "code{display:block;margin-top:14px;font-size:11px;color:#475569;word-break:break-all;"
                + "background:#eef2f7;border-radius:10px;padding:10px}</style></head><body>"
                + "<h1>网页暂时无法打开</h1>"
                + "<p>" + safeReason + "<br>请检查网络连接后点按下方「刷新」重试。</p>"
                + "<code>" + safeUrl + "</code></body></html>";
        webView.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
    }

    private void setProgressVisible(boolean visible, int progress) {
        if (progressBar == null) return;
        progressBar.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (visible) progressBar.setProgress(Math.max(0, Math.min(100, progress)));
    }

    private void updateNav() {
        if (backNav != null) {
            backNav.setAlpha(webView.canGoBack() ? 1f : 0.4f);
        }
        if (forwardNav != null) {
            forwardNav.setAlpha(webView.canGoForward() ? 1f : 0.4f);
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (webView != null) webView.onPause();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.stopLoading();
            ViewGroup parent = (ViewGroup) webView.getParent();
            if (parent != null) parent.removeView(webView);
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    // Test accessors
    WebView webView() {
        return webView;
    }

    EditText addressBar() {
        return addressBar;
    }
}
