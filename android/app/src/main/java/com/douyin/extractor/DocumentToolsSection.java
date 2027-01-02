package com.douyin.extractor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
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
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 1.062 WPS 风格离线文档工作台（与提取工具分开）：
 * 首页（打开文档 / 多图 OCR / 扫描件 PDF OCR / 新建 / 最近文档 / 草稿续编）+ 编辑器（功能区 Ribbon：
 * 开始 / 插入 / 排版 / 视图 / 导出；撤销重做、标题/加粗/斜体/列表/引用/表格/代码块、
 * 实时 HTML 预览、字号调节、一键排版、查找替换、DOCX/XLSX/PDF/HTML/TXT/CSV 导出）。
 * 使用唯一离线 Noto Sans SC 字体与离线 tessdata_best OCR 模型，全程不上传文件。
 */
public class DocumentToolsSection extends ContextWrapper {
    private final Activity host;
    private final Runnable onExit;

    private static final int REQUEST_OPEN = 4101;
    private static final int REQUEST_IMAGES = 4102;
    private static final int REQUEST_PDF = 4103;
    private static final String PREFS = "omni_doc_tools_prefs";
    private static final String KEY_DRAFT = "draft_body";
    private static final String KEY_DRAFT_TIME = "draft_time";

    private static final int COLOR_BG = 0xFFF2F5F9;
    private static final int COLOR_SURFACE = 0xFFFFFFFF;
    private static final int COLOR_INK = 0xFF0F172A;
    private static final int COLOR_MUTED = 0xFF64748B;
    private static final int COLOR_PRIMARY = 0xFF2563EB;
    private static final int COLOR_PRIMARY_SOFT = 0xFFEAF1FF;
    private static final int COLOR_BORDER = 0xFFDCE5F2;
    private static final int COLOR_TEAL = 0xFF0D9488;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<View> lockableViews = new ArrayList<>();
    private final ArrayList<String> undoStack = new ArrayList<>();
    private final ArrayList<String> redoStack = new ArrayList<>();
    private boolean previewMode;
    private boolean fullPreview;
    private final Runnable autosaveTask = this::saveDraft;
    private final Runnable livePreviewTask = () -> {
        if (previewMode) renderPreview(false);
    };

    private FrameLayout contentHost;
    private LinearLayout homeView;
    private LinearLayout editorView;
    private LinearLayout recentList;
    private LinearLayout draftSlot;
    private TextView homeStatus;
    private TextView docNameView;
    private TextView status;
    private TextView info;
    private EditText editor;
    private WebView previewWeb;
    private TextView previewHeader;
    private Button previewButton;
    private LinearLayout ribbonActions;
    private LinearLayout ribbonTabs;
    private final TextView[] tabViews = new TextView[5];
    private final String[] TABS = {"开始", "插入", "排版", "视图", "导出"};
    private int activeTab = 0;

    private File sourceFile;
    private Typeface docFont = Typeface.DEFAULT;
    private View rootView;
    private boolean busy;
    private boolean suppressWatcher;
    private String lastPreviewMarkup = "";
    private int previewScrollY;
    private String lastLoadedText = "";
    private String lastTextSnapshot = "";
    private String pendingBefore = "";
    private long lastEditAt;
    private int editorFontSize = 15;

    public DocumentToolsSection(Activity host, Runnable onExit) {
        super(host);
        this.host = host;
        this.onExit = onExit;
    }

    View createView() {
        PdfBoxText.init(this);
        docFont = OmniFonts.cached() != null ? OmniFonts.cached() : Typeface.DEFAULT;
        buildUi();
        loadFontAsync();
        refreshHome();
        return rootView;
    }

    private void runOnUiThread(Runnable action) {
        host.runOnUiThread(action);
    }

    private boolean isFinishing() {
        return host.isFinishing();
    }

    private boolean isDestroyed() {
        return host.isDestroyed();
    }

    private void startActivityForResult(Intent intent, int requestCode) {
        host.startActivityForResult(intent, requestCode);
    }

    /** 顶部/页面返回：编辑器先回文档首页，否则回到提取器。 */
    void goBack() {
        if (editorView != null && editorView.getVisibility() == View.VISIBLE && !busy) {
            showHome();
            return;
        }
        if (onExit != null) onExit.run();
    }

    /** 返回 true 表示已处理（编辑器回首页）；false 交给宿主回到提取器。 */
    boolean handleBack() {
        if (editorView != null && editorView.getVisibility() == View.VISIBLE && !busy) {
            showHome();
            return true;
        }
        return false;
    }

    /** 再次点击顶部「文档工具」：若在编辑器则回到文档首页。 */
    void handleTopReselect() {
        if (editorView != null && editorView.getVisibility() == View.VISIBLE && !busy) {
            showHome();
        }
    }

    void onHostPause() {
        mainHandler.removeCallbacks(autosaveTask);
        saveDraft();
    }

    void onHostDestroy() {
        mainHandler.removeCallbacks(autosaveTask);
        mainHandler.removeCallbacks(livePreviewTask);
        if (previewWeb != null) {
            previewWeb.stopLoading();
            ViewGroup parent = (ViewGroup) previewWeb.getParent();
            if (parent != null) parent.removeView(previewWeb);
            previewWeb.destroy();
            previewWeb = null;
        }
    }

    /** 唯一离线字体（约 8MB Noto Sans SC）：优先复用主界面后台预加载的全局缓存。 */
    private void loadFontAsync() {
        Typeface ready = OmniFonts.cached();
        if (ready != null) {
            applyLoadedFont(ready);
            return;
        }
        OmniFonts.load(this, () -> {
            if (isFinishing() || isDestroyed()) return;
            Typeface loaded = OmniFonts.cached();
            if (loaded != null) applyLoadedFont(loaded);
        });
    }

    private void applyLoadedFont(Typeface loaded) {
        docFont = loaded;
        applyTypeface(rootView, loaded);
        if (previewMode) renderPreview(false);
    }

    private void applyTypeface(View view, Typeface typeface) {
        if (view == null || typeface == null) return;
        // WebView 内部有自己的 Chromium 文本渲染，不递归修改其子 View。
        if (view instanceof WebView) return;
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

    private GradientDrawable roundedStroke(int color, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable bg = rounded(color, radiusDp);
        bg.setStroke(dp(strokeDp), strokeColor);
        return bg;
    }

    private Button actionButton(String label, boolean primary, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(13f);
        button.setTextColor(primary ? 0xFFFFFFFF : COLOR_INK);
        button.setBackground(rounded(primary ? COLOR_PRIMARY : COLOR_SURFACE, 14f));
        button.setPadding(dp(10), 0, dp(10), 0);
        button.setMinHeight(dp(44));
        button.setTypeface(docFont);
        button.setOnClickListener(listener);
        lockableViews.add(button);
        return button;
    }

    private Button chipButton(String label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(12f);
        button.setTextColor(COLOR_INK);
        button.setBackground(roundedStroke(COLOR_SURFACE, 10f, COLOR_BORDER, 1f));
        button.setPadding(dp(10), 0, dp(10), 0);
        button.setMinHeight(dp(38));
        button.setMinWidth(dp(48));
        button.setTypeface(docFont);
        button.setSingleLine(true);
        button.setOnClickListener(listener);
        lockableViews.add(button);
        return button;
    }

    private LinearLayout.LayoutParams rowParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(4), 0, dp(4), 0);
        return lp;
    }

    // ------------------------------------------------------------ UI build
    private void buildUi() {
        FrameLayout content = new FrameLayout(this);
        content.setBackgroundColor(COLOR_BG);
        homeView = buildHomeView();
        // 编辑器和预览 WebView 仍延迟到首次打开/新建文档时再构建，预热只构建首页。
        content.addView(homeView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        contentHost = content;
        rootView = content;
    }

    private LinearLayout buildHomeView() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(COLOR_BG);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(10), dp(12), dp(10));
        header.setBackgroundColor(COLOR_SURFACE);
        header.setElevation(dp(2));
        Button back = actionButton("← 返回", false, v -> goBack());
        header.addView(back, new LinearLayout.LayoutParams(dp(80), dp(40)));
        TextView title = new TextView(this);
        title.setText("WPS 文档工具箱");
        title.setTextColor(COLOR_INK);
        title.setTextSize(18f);
        title.setTypeface(docFont, Typeface.BOLD);
        title.setPadding(dp(10), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView badge = new TextView(this);
        badge.setText("离线 · 本地处理");
        badge.setTextSize(11f);
        badge.setTextColor(COLOR_TEAL);
        badge.setBackground(rounded(0xFFE6F4F1, 10f));
        badge.setPadding(dp(8), dp(4), dp(8), dp(4));
        header.addView(badge);
        page.addView(header);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14), dp(12), dp(14), dp(26));
        scroll.addView(body);
        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Hero banner
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable heroBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF2563EB, 0xFF0D9488});
        heroBg.setCornerRadius(dp(18));
        hero.setBackground(heroBg);
        hero.setPadding(dp(18), dp(16), dp(18), dp(16));
        TextView heroTitle = new TextView(this);
        heroTitle.setText("全能文档工作台");
        heroTitle.setTextColor(Color.WHITE);
        heroTitle.setTextSize(20f);
        heroTitle.setTypeface(docFont, Typeface.BOLD);
        hero.addView(heroTitle);
        TextView heroSub = new TextView(this);
        heroSub.setText("打开、扫描、排版、编辑、导出，一站式离线完成\nDOCX · XLSX · PPTX · PDF · TXT · MD · HTML · CSV");
        heroSub.setTextColor(0xE6FFFFFF);
        heroSub.setTextSize(12.5f);
        heroSub.setLineSpacing(dp(2), 1f);
        heroSub.setPadding(0, dp(6), 0, 0);
        hero.addView(heroSub);
        body.addView(hero);

        homeStatus = new TextView(this);
        homeStatus.setText("所有解析、OCR、排版与导出均在本机离线完成，不上传文件。");
        homeStatus.setTextSize(12f);
        homeStatus.setTextColor(COLOR_MUTED);
        homeStatus.setPadding(dp(2), dp(10), dp(2), dp(8));
        body.addView(homeStatus);

        // Quick cards 2x2
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.addView(quickCard("文", 0xFF2563EB, "打开文档", "PDF / Office / TXT / MD / HTML", v -> openDocument()), rowParams());
        row1.addView(quickCard("图", 0xFF0D9488, "图片 OCR", "多选图片 · 高精度中英文识别", v -> pickImages()), rowParams());
        body.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setPadding(0, dp(8), 0, 0);
        row2.addView(quickCard("扫", 0xFF7C3AED, "扫描件 PDF OCR", "逐页识别 · 保留页码与进度", v -> pickPdf()), rowParams());
        row2.addView(quickCard("新", 0xFFEA580C, "新建文档", "空白文档 · 富文本排版", v -> newDocument()), rowParams());
        body.addView(row2);

        draftSlot = new LinearLayout(this);
        draftSlot.setOrientation(LinearLayout.VERTICAL);
        body.addView(draftSlot);

        // Recent documents
        LinearLayout recentHeader = new LinearLayout(this);
        recentHeader.setOrientation(LinearLayout.HORIZONTAL);
        recentHeader.setGravity(Gravity.CENTER_VERTICAL);
        recentHeader.setPadding(dp(2), dp(18), dp(2), dp(6));
        TextView recentTitle = new TextView(this);
        recentTitle.setText("最近文档");
        recentTitle.setTextSize(15f);
        recentTitle.setTextColor(COLOR_INK);
        recentTitle.setTypeface(docFont, Typeface.BOLD);
        recentHeader.addView(recentTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView refresh = new TextView(this);
        refresh.setText("刷新");
        refresh.setTextColor(COLOR_PRIMARY);
        refresh.setTextSize(13f);
        refresh.setPadding(dp(8), dp(4), dp(8), dp(4));
        refresh.setOnClickListener(v -> refreshHome());
        recentHeader.addView(refresh);
        body.addView(recentHeader);

        recentList = new LinearLayout(this);
        recentList.setOrientation(LinearLayout.VERTICAL);
        body.addView(recentList);

        TextView footer = new TextView(this);
        footer.setText("查找替换保留 Office 原始结构 · 导出文件保存在应用文档目录 wps_lab · 字体与 OCR 模型均离线内置");
        footer.setTextSize(11.5f);
        footer.setTextColor(COLOR_MUTED);
        footer.setPadding(dp(2), dp(18), dp(2), dp(4));
        body.addView(footer);

        return page;
    }

    private LinearLayout quickCard(String badgeText, int accent, String title, String desc,
                                   View.OnClickListener listener) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundedStroke(COLOR_SURFACE, 16f, COLOR_BORDER, 1f));
        card.setPadding(dp(14), dp(14), dp(12), dp(14));
        card.setElevation(dp(1));
        card.setClickable(true);
        card.setOnClickListener(v -> {
            if (busy) return;
            listener.onClick(v);
        });
        lockableViews.add(card);
        TextView badge = new TextView(this);
        badge.setText(badgeText);
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(15f);
        badge.setTypeface(docFont, Typeface.BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(rounded(accent, 10f));
        card.addView(badge, new LinearLayout.LayoutParams(dp(34), dp(34)));
        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(COLOR_INK);
        titleView.setTextSize(14.5f);
        titleView.setTypeface(docFont, Typeface.BOLD);
        titleView.setPadding(0, dp(8), 0, dp(2));
        card.addView(titleView);
        TextView descView = new TextView(this);
        descView.setText(desc);
        descView.setTextColor(COLOR_MUTED);
        descView.setTextSize(11.5f);
        descView.setLineSpacing(dp(1), 1f);
        card.addView(descView);
        return card;
    }

    private void ensureEditorView() {
        if (editorView != null) return;
        editorView = buildEditorView();
        editorView.setVisibility(View.GONE);
        contentHost.addView(editorView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (docFont != null) applyTypeface(editorView, docFont);
    }

    private LinearLayout buildEditorView() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(COLOR_BG);

        // Top bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), dp(8), dp(10), dp(8));
        top.setBackgroundColor(COLOR_SURFACE);
        top.setElevation(dp(2));
        Button backHome = actionButton("← 首页", false, v -> {
            if (!busy) showHome();
        });
        top.addView(backHome, new LinearLayout.LayoutParams(dp(82), dp(40)));
        docNameView = new TextView(this);
        docNameView.setText("未命名文档");
        docNameView.setTextColor(COLOR_INK);
        docNameView.setTextSize(15.5f);
        docNameView.setTypeface(docFont, Typeface.BOLD);
        docNameView.setSingleLine(true);
        docNameView.setPadding(dp(8), 0, dp(4), 0);
        top.addView(docNameView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        previewButton = actionButton("预览", false, v -> togglePreview());
        top.addView(previewButton, new LinearLayout.LayoutParams(dp(68), dp(38)));
        page.addView(top);

        // Ribbon tabs
        HorizontalScrollView tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.setBackgroundColor(COLOR_SURFACE);
        ribbonTabs = new LinearLayout(this);
        ribbonTabs.setOrientation(LinearLayout.HORIZONTAL);
        ribbonTabs.setPadding(dp(8), dp(4), dp(8), dp(6));
        for (int i = 0; i < TABS.length; i++) {
            final int index = i;
            TextView tab = new TextView(this);
            tab.setText(TABS[i]);
            tab.setTextSize(13f);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(dp(16), dp(7), dp(16), dp(7));
            tab.setOnClickListener(v -> selectTab(index));
            tabViews[i] = tab;
            ribbonTabs.addView(tab);
        }
        tabScroll.addView(ribbonTabs);
        page.addView(tabScroll);

        // Ribbon actions (horizontal scroll)
        HorizontalScrollView actionScroll = new HorizontalScrollView(this);
        actionScroll.setHorizontalScrollBarEnabled(false);
        actionScroll.setBackgroundColor(COLOR_BG);
        ribbonActions = new LinearLayout(this);
        ribbonActions.setOrientation(LinearLayout.HORIZONTAL);
        ribbonActions.setPadding(dp(8), dp(7), dp(8), dp(7));
        actionScroll.addView(ribbonActions);
        page.addView(actionScroll);

        // Status strip
        status = new TextView(this);
        status.setText("打开文档或新建文档开始编辑");
        status.setTextSize(12f);
        status.setTextColor(COLOR_PRIMARY);
        status.setBackgroundColor(COLOR_PRIMARY_SOFT);
        status.setPadding(dp(12), dp(7), dp(12), dp(7));
        status.setSingleLine(false);
        status.setMaxLines(2);
        page.addView(status);

        // Editor / preview area（1.12：支持实时分屏预览）
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(10), dp(12), dp(8));
        editor = new EditText(this);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setTextSize(TypedValue.COMPLEX_UNIT_SP, editorFontSize);
        editor.setTextColor(COLOR_INK);
        editor.setHint("在此输入或粘贴内容…\n\n支持 WPS 风格富文本标记：\n# 一级标题  ## 二级标题\n**加粗**  *斜体*  `行内代码`\n- 无序列表  1. 有序列表  > 引用\n| 列1 | 列2 | 表格 |\n\n上方功能区可一键插入格式、预览并导出 DOCX / XLSX / PDF / HTML / TXT / CSV。");
        editor.setHintTextColor(0xFF94A3B8);
        editor.setTypeface(docFont);
        editor.setBackground(roundedStroke(COLOR_SURFACE, 14f, COLOR_BORDER, 1f));
        editor.setPadding(dp(14), dp(14), dp(14), dp(14));
        editor.setVerticalScrollBarEnabled(true);
        editor.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                if (!suppressWatcher && s != null) pendingBefore = s.toString();
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                // no-op
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (suppressWatcher) return;
                String now = s == null ? "" : s.toString();
                if (now.equals(lastTextSnapshot)) return;
                long time = android.os.SystemClock.uptimeMillis();
                if (time - lastEditAt > 650L && !pendingBefore.equals(now)) {
                    pushUndoSnapshot(pendingBefore);
                }
                lastEditAt = time;
                lastTextSnapshot = now;
                refreshStats();
                scheduleAutosave();
                if (previewMode) {
                    mainHandler.removeCallbacks(livePreviewTask);
                    mainHandler.postDelayed(livePreviewTask, 240L);
                }
            }
        });
        content.addView(editor, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        previewHeader = new TextView(this);
        previewHeader.setText("实时预览（编辑后自动刷新）");
        previewHeader.setTextSize(11.5f);
        previewHeader.setTextColor(COLOR_PRIMARY);
        previewHeader.setGravity(Gravity.CENTER_VERTICAL);
        previewHeader.setPadding(dp(4), dp(6), dp(4), dp(4));
        previewHeader.setVisibility(View.GONE);
        content.addView(previewHeader, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        previewWeb = new WebView(this);
        previewWeb.setVisibility(View.GONE);
        previewWeb.setBackgroundColor(Color.WHITE);
        previewWeb.getSettings().setJavaScriptEnabled(false);
        previewWeb.getSettings().setBuiltInZoomControls(false);
        previewWeb.getSettings().setSupportZoom(false);
        previewWeb.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                if (previewScrollY > 0) view.scrollTo(0, previewScrollY);
            }
        });
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        previewLp.topMargin = dp(6);
        content.addView(previewWeb, previewLp);
        page.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom info bar
        info = new TextView(this);
        info.setText("字数：0 · 词数：0 · 段落：0 · 行数：0 · 预计：0 页");
        info.setTextSize(11.5f);
        info.setTextColor(COLOR_MUTED);
        info.setGravity(Gravity.CENTER);
        info.setPadding(dp(8), dp(7), dp(8), dp(7));
        info.setBackgroundColor(COLOR_SURFACE);
        page.addView(info);

        selectTab(0);
        return page;
    }

    private void selectTab(int index) {
        activeTab = index;
        for (int i = 0; i < tabViews.length; i++) {
            TextView tab = tabViews[i];
            if (tab == null) continue;
            boolean selected = i == index;
            tab.setTextColor(selected ? COLOR_PRIMARY : COLOR_MUTED);
            tab.setTypeface(docFont, selected ? Typeface.BOLD : Typeface.NORMAL);
            tab.setBackground(selected ? rounded(COLOR_PRIMARY_SOFT, 10f) : null);
        }
        rebuildRibbonActions();
    }

    private void rebuildRibbonActions() {
        if (ribbonActions == null) return;
        ribbonActions.removeAllViews();
        switch (activeTab) {
            case 0: // 开始
                addChip("撤销", v -> undo());
                addChip("重做", v -> redo());
                addChip("加粗", v -> wrapSelection("**", "**", "加粗文字"));
                addChip("斜体", v -> wrapSelection("*", "*", "斜体文字"));
                addChip("行内代码", v -> wrapSelection("`", "`", "代码"));
                addChip("标题 1", v -> prefixLines("# "));
                addChip("标题 2", v -> prefixLines("## "));
                addChip("标题 3", v -> prefixLines("### "));
                addChip("查找替换", v -> showReplaceDialog());
                addChip("字数统计", v -> showStatsDialog());
                break;
            case 1: // 插入
                addChip("无序列表", v -> prefixLines("- "));
                addChip("有序列表", v -> prefixNumbered());
                addChip("引用", v -> prefixLines("> "));
                addChip("分割线", v -> insertTextBlock("\n---\n"));
                addChip("代码块", v -> insertCodeBlock());
                addChip("表格", v -> insertTable());
                addChip("链接", v -> insertTextAtCursor("[链接文字](https://example.com)"));
                break;
            case 2: // 排版
                addChip("一键排版", v -> smartFormat());
                addChip("清除空行", v -> removeEmptyLines());
                addChip("转纯文本", v -> convertToPlainText());
                addChip("移除标记", v -> convertToPlainText());
                addChip("首行缩进", v -> prefixParagraphIndent());
                break;
            case 3: // 视图
                addChip(previewMode ? "关闭预览" : "实时预览", v -> togglePreview());
                addChip(fullPreview ? "退出全屏" : "全屏预览", v -> toggleFullPreview());
                addChip("字号 −", v -> changeFontSize(-1));
                addChip("字号 ＋", v -> changeFontSize(1));
                addChip("重置字号", v -> resetFontSize());
                addChip("刷新预览", v -> {
                    if (!previewMode) {
                        togglePreview();
                    } else {
                        renderPreview(true);
                    }
                });
                break;
            case 4: // 导出
                addChip("导出 DOCX", v -> exportDocx());
                addChip("导出 XLSX", v -> exportXlsx());
                addChip("导出 PDF", v -> exportPdf());
                addChip("导出 HTML", v -> exportHtml());
                addChip("排版 TXT", v -> exportTxt());
                addChip("导出 CSV", v -> exportCsv());
                break;
            default:
                break;
        }
    }

    private void addChip(String label, View.OnClickListener listener) {
        Button chip = chipButton(label, listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(3), 0, dp(3), 0);
        ribbonActions.addView(chip, lp);
        chip.setEnabled(!busy);
        chip.setAlpha(busy ? 0.45f : 1f);
    }

    // ------------------------------------------------------------ Home logic
    private void refreshHome() {
        if (recentList == null) return;
        refreshDraftCard();
        recentList.removeAllViews();
        List<File> files = new ArrayList<>();
        collectDocuments(outputDir(), files);
        File base = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if (base != null) collectDocuments(new File(base, "douyin_docs"), files);
        Collections.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        if (files.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("还没有文档\n点击上方「打开文档」选择文件，或用「图片 OCR」「扫描件 PDF OCR」快速识别后保存到 wps_lab。");
            empty.setTextSize(12.5f);
            empty.setTextColor(COLOR_MUTED);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(12), dp(26), dp(12), dp(26));
            empty.setBackground(roundedStroke(COLOR_SURFACE, 14f, COLOR_BORDER, 1f));
            recentList.addView(empty);
            return;
        }
        int limit = Math.min(files.size(), 8);
        for (int i = 0; i < limit; i++) {
            final File file = files.get(i);
            recentList.addView(recentRow(file));
        }
    }

    private void collectDocuments(File dir, List<File> out) {
        if (dir == null || !dir.isDirectory()) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File file : children) {
            if (file.isFile() && !file.getName().startsWith(".")) out.add(file);
        }
    }

    private void refreshDraftCard() {
        if (draftSlot == null) return;
        draftSlot.removeAllViews();
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String draft = prefs.getString(KEY_DRAFT, "");
        if (draft == null || draft.trim().isEmpty()) return;
        long time = prefs.getLong(KEY_DRAFT_TIME, 0L);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(roundedStroke(0xFFFFF7ED, 14f, 0xFFFED7AA, 1f));
        card.setPadding(dp(14), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = dp(12);
        card.setClickable(true);
        card.setOnClickListener(v -> {
            if (busy) return;
            restoreDraft();
        });
        lockableViews.add(card);
        TextView badge = new TextView(this);
        badge.setText("稿");
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(13f);
        badge.setTypeface(docFont, Typeface.BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(rounded(0xFFEA580C, 9f));
        card.addView(badge, new LinearLayout.LayoutParams(dp(32), dp(32)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(10), 0, 0, 0);
        TextView title = new TextView(this);
        title.setText("继续编辑草稿");
        title.setTextSize(13.5f);
        title.setTextColor(COLOR_INK);
        title.setTypeface(docFont, Typeface.BOLD);
        texts.addView(title);
        TextView sub = new TextView(this);
        sub.setText("自动保存于 " + formatTime(time) + " · 点击恢复");
        sub.setTextSize(11.5f);
        sub.setTextColor(COLOR_MUTED);
        texts.addView(sub);
        card.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView arrow = new TextView(this);
        arrow.setText("›");
        arrow.setTextSize(22f);
        arrow.setTextColor(0xFFEA580C);
        card.addView(arrow);
        draftSlot.addView(card, cardLp);
    }

    private View recentRow(File file) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(roundedStroke(COLOR_SURFACE, 12f, COLOR_BORDER, 1f));
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        row.setLayoutParams(lp);
        row.setClickable(true);
        row.setOnClickListener(v -> {
            if (busy) return;
            openLocalFile(file);
        });
        String ext = OfficeDocumentToolkit.extension(file).toUpperCase(Locale.ROOT);
        int color = docColor(ext);
        TextView badge = new TextView(this);
        badge.setText(ext.isEmpty() ? "DOC" : (ext.length() > 4 ? ext.substring(0, 4) : ext));
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(10f);
        badge.setTypeface(docFont, Typeface.BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(rounded(color, 9f));
        row.addView(badge, new LinearLayout.LayoutParams(dp(42), dp(36)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(10), 0, 0, 0);
        TextView name = new TextView(this);
        name.setText(file.getName());
        name.setTextSize(13.5f);
        name.setTextColor(COLOR_INK);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        texts.addView(name);
        TextView meta = new TextView(this);
        meta.setText(formatSize(file.length()) + " · " + formatTime(file.lastModified()));
        meta.setTextSize(11f);
        meta.setTextColor(COLOR_MUTED);
        texts.addView(meta);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView previewBtn = new TextView(this);
        previewBtn.setText("预览");
        previewBtn.setTextSize(12.5f);
        previewBtn.setTextColor(COLOR_TEAL);
        previewBtn.setPadding(dp(8), dp(4), dp(4), dp(4));
        previewBtn.setContentDescription("实时预览 " + file.getName());
        previewBtn.setOnClickListener(v -> FilePreviewActivity.openLocal(host, file));
        row.addView(previewBtn);
        TextView open = new TextView(this);
        open.setText("打开");
        open.setTextSize(12.5f);
        open.setTextColor(COLOR_PRIMARY);
        open.setPadding(dp(8), dp(4), dp(2), dp(4));
        row.addView(open);
        return row;
    }

    private int docColor(String ext) {
        if ("PDF".equals(ext)) return 0xFFDC2626;
        if ("DOCX".equals(ext) || "DOC".equals(ext)) return 0xFF2563EB;
        if ("XLSX".equals(ext) || "XLS".equals(ext) || "CSV".equals(ext)) return 0xFF16A34A;
        if ("PPTX".equals(ext) || "PPT".equals(ext)) return 0xFFEA580C;
        if ("HTML".equals(ext) || "HTM".equals(ext)) return 0xFF7C3AED;
        return 0xFF475569;
    }

    private void resetPreviewState() {
        previewMode = false;
        fullPreview = false;
        lastPreviewMarkup = "";
        previewScrollY = 0;
        if (previewHeader != null) previewHeader.setVisibility(View.GONE);
        if (previewWeb != null) {
            previewWeb.setVisibility(View.GONE);
            previewWeb.stopLoading();
        }
        if (previewButton != null) previewButton.setText("预览");
        applyPreviewLayout();
    }

    private void applyPreviewLayout() {
        if (editor == null || previewWeb == null) return;
        ViewGroup.LayoutParams eLp = editor.getLayoutParams();
        ViewGroup.LayoutParams pLp = previewWeb.getLayoutParams();
        if (!(eLp instanceof LinearLayout.LayoutParams) || !(pLp instanceof LinearLayout.LayoutParams)) return;
        LinearLayout.LayoutParams editorLp = (LinearLayout.LayoutParams) eLp;
        LinearLayout.LayoutParams webLp = (LinearLayout.LayoutParams) pLp;
        if (previewMode) {
            previewWeb.setVisibility(View.VISIBLE);
            webLp.height = 0;
            webLp.weight = 1f;
            if (fullPreview) {
                editor.setVisibility(View.GONE);
            } else {
                editor.setVisibility(View.VISIBLE);
                editorLp.height = 0;
                editorLp.weight = 1f;
            }
        } else {
            previewWeb.setVisibility(View.GONE);
            editor.setVisibility(View.VISIBLE);
            editorLp.height = 0;
            editorLp.weight = 1f;
        }
        editor.setLayoutParams(editorLp);
        previewWeb.setLayoutParams(webLp);
        if (previewHeader != null) {
            previewHeader.setText(fullPreview ? "全屏预览（编辑后自动刷新）" : "实时预览（编辑后自动刷新）");
        }
    }

    private void showHome() {
        saveDraft();
        resetPreviewState();
        refreshHome();
        if (homeView != null) homeView.setVisibility(View.VISIBLE);
        if (editorView != null) editorView.setVisibility(View.GONE);
    }

    private void enterEditor() {
        ensureEditorView();
        if (homeView != null) homeView.setVisibility(View.GONE);
        if (editorView != null) editorView.setVisibility(View.VISIBLE);
        refreshStats();
    }

    private void newDocument() {
        ensureEditorView();
        sourceFile = null;
        resetPreviewState();
        applyEditorText("", false);
        docNameView.setText("未命名文档");
        setStatus("已新建空白文档 · 输入内容后可在「导出」中生成 DOCX / XLSX / PDF / HTML");
        enterEditor();
        editor.requestFocus();
    }

    private void restoreDraft() {
        ensureEditorView();
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String draft = prefs.getString(KEY_DRAFT, "");
        if (draft == null || draft.trim().isEmpty()) {
            refreshHome();
            return;
        }
        sourceFile = null;
        applyEditorText(draft, false);
        docNameView.setText("草稿 · " + formatTime(prefs.getLong(KEY_DRAFT_TIME, 0L)));
        setStatus("已恢复自动保存的草稿（建议在「导出」中另存为正式文档）");
        enterEditor();
    }

    // ------------------------------------------------------------ Document opening
    private void openDocument() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                "text/plain", "text/markdown", "text/html", "text/csv",
                "image/jpeg", "image/png", "image/webp", "image/bmp"
        });
        try {
            startActivityForResult(intent, REQUEST_OPEN);
        } catch (RuntimeException e) {
            toast("无法打开系统文件选择器：" + e.getMessage());
        }
    }

    private void pickImages() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "image/jpeg", "image/png", "image/webp", "image/bmp", "image/tiff"
        });
        try {
            startActivityForResult(intent, REQUEST_IMAGES);
        } catch (RuntimeException e) {
            toast("无法打开图片选择器：" + e.getMessage());
        }
    }

    private void pickPdf() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/pdf");
        try {
            startActivityForResult(intent, REQUEST_PDF);
        } catch (RuntimeException e) {
            toast("无法打开 PDF 选择器：" + e.getMessage());
        }
    }

    boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        if (resultCode != Activity.RESULT_OK || data == null) return false;
        if (requestCode == REQUEST_OPEN && data.getData() != null) {
            Uri uri = data.getData();
            openFromUri(uri, displayName(uri));
            return true;
        } else if (requestCode == REQUEST_IMAGES) {
            List<Uri> uris = new ArrayList<>();
            ClipData clip = data.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    Uri uri = clip.getItemAt(i).getUri();
                    if (uri != null) uris.add(uri);
                }
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            if (!uris.isEmpty()) openImagesOcr(uris);
            return true;
        } else if (requestCode == REQUEST_PDF && data.getData() != null) {
            Uri uri = data.getData();
            openPdfOcr(uri, displayName(uri));
            return true;
        }
        return false;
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

    private File copyUriToCache(Uri uri, String name) throws Exception {
        File cache = new File(getCacheDir(), "wps_input_" + System.currentTimeMillis() + "_" + name);
        try (InputStream in = getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(cache)) {
            if (in == null) throw new java.io.IOException("无法读取所选文件");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) out.write(buffer, 0, read);
        }
        return cache;
    }

    /** 在后台线程复制并解析所选文档，避免大文件阻塞主线程或重复点击串台。 */
    private void openFromUri(final Uri uri, final String name) {
        if (busy) return;
        setBusy(true);
        setStatus("正在解析 " + name + " …");
        new Thread(() -> {
            File cache = null;
            try {
                cache = copyUriToCache(uri, name);
                final String ext = OfficeDocumentToolkit.extension(cache);
                final boolean image = OcrEngine.isImageExtension(ext);
                String text;
                String summary;
                if (image) {
                    final String fileName = cache.getName();
                    postUi(() -> setStatus("正在 OCR 识别 " + fileName + " …"));
                    OcrEngine.OcrResult result = OcrEngine.recognizeDetailed(
                            getApplicationContext(), cache, new OcrEngine.OcrOptions());
                    text = result.text;
                    summary = "OCR 已识别 " + fileName + " · " + text.length() + " 字符 · 置信度 "
                            + Math.round(result.confidence) + "%"
                            + (result.enhanced ? " · 已自动增强" : "");
                } else {
                    text = OfficeDocumentToolkit.extractText(cache);
                    if (ext.equals("pdf") && text.trim().length() < 24) {
                        final String fileName = cache.getName();
                        postUi(() -> setStatus("检测到扫描件 PDF，正在逐页 OCR " + fileName + " …"));
                        text = OcrEngine.recognizePdf(getApplicationContext(), cache, 30,
                                (cur, total) -> postUi(() -> setStatus(
                                        "扫描件 OCR 第 " + cur + " / " + total + " 页…")));
                        summary = "扫描件 OCR 已识别 " + fileName + " · " + text.length() + " 字符";
                    } else {
                        summary = "已打开 " + cache.getName() + " · " + text.length() + " 字符（可编辑后导出）";
                    }
                }
                final File finalCache = cache;
                final String finalText = text;
                final String finalSummary = summary;
                postUi(() -> {
                    ensureEditorView();
                    sourceFile = finalCache;
                    docNameView.setText(finalCache.getName());
                    applyEditorText(finalText, false);
                    lastLoadedText = finalText;
                    setStatus(finalSummary);
                    enterEditor();
                    setBusy(false);
                });
            } catch (final Exception e) {
                if (cache != null) {
                    //noinspection ResultOfMethodCallIgnored
                    cache.delete();
                }
                postUi(() -> {
                    setStatus("解析失败：" + e.getMessage());
                    toast("解析失败：" + e.getMessage());
                    setBusy(false);
                });
            }
        }, "doc-open").start();
    }

    /** 多选图片批量 OCR：逐张显示进度，结果按图片分节追加，保留每张图片的识别文本。 */
    private void openImagesOcr(final List<Uri> uris) {
        if (busy) return;
        setBusy(true);
        setStatus("正在准备识别 " + uris.size() + " 张图片…");
        new Thread(() -> {
            StringBuilder combined = new StringBuilder();
            int success = 0;
            double confidenceSum = 0;
            int enhancedCount = 0;
            int totalChars = 0;
            for (int i = 0; i < uris.size(); i++) {
                final int index = i + 1;
                final int total = uris.size();
                File cache = null;
                String label = "图片 " + index;
                try {
                    Uri uri = uris.get(i);
                    String name = displayName(uri);
                    if (name == null || name.isEmpty() || "document".equals(name)) {
                        name = "image_" + index + ".jpg";
                    }
                    final String fileName = name;
                    postUi(() -> setStatus("正在 OCR 第 " + index + " / " + total + " 张：" + fileName));
                    cache = copyUriToCache(uri, name);
                    OcrEngine.OcrResult result = OcrEngine.recognizeDetailed(
                            getApplicationContext(), cache, new OcrEngine.OcrOptions());
                    if (combined.length() > 0) combined.append("\n\n");
                    combined.append("--- 图片 ").append(index).append(" / ").append(total)
                            .append(": ").append(name).append(" ---\n");
                    combined.append(result.text == null ? "" : result.text.trim());
                    success++;
                    confidenceSum += result.confidence;
                    if (result.enhanced) enhancedCount++;
                    totalChars += result.text == null ? 0 : result.text.length();
                } catch (final Exception e) {
                    if (combined.length() > 0) combined.append("\n\n");
                    combined.append("--- 图片 ").append(index).append(" / ").append(total)
                            .append(": ").append(label).append(" ---\n[识别失败] ").append(e.getMessage());
                } finally {
                    if (cache != null) {
                        //noinspection ResultOfMethodCallIgnored
                        cache.delete();
                    }
                }
            }
            final String text = combined.toString().trim();
            final int ok = success;
            final int enhanced = enhancedCount;
            final double avgConfidence = success > 0 ? confidenceSum / success : 0;
            final int chars = totalChars;
            postUi(() -> {
                    ensureEditorView();
                if (ok == 0) {
                    setStatus("图片 OCR 全部失败，请重试或检查图片格式");
                    toast("图片 OCR 失败");
                    setBusy(false);
                    return;
                }
                sourceFile = null;
                docNameView.setText("OCR 结果 · " + ok + " 张图片");
                applyEditorText(text, false);
                setStatus("已完成 " + ok + " / " + uris.size() + " 张图片 OCR · " + chars
                        + " 字符 · 平均置信度 " + Math.round(avgConfidence) + "%"
                        + (enhanced > 0 ? " · 自动增强 " + enhanced + " 张" : ""));
                enterEditor();
                setBusy(false);
            });
        }, "doc-ocr-images").start();
    }

    /** 扫描件 PDF 逐页 OCR（最多 30 页，超出会提示拆分）。 */
    private void openPdfOcr(final Uri uri, final String name) {
        if (busy) return;
        setBusy(true);
        setStatus("正在准备扫描件 OCR：" + name);
        new Thread(() -> {
            File cache = null;
            try {
                cache = copyUriToCache(uri, name);
                final String fileName = cache.getName();
                String text = OcrEngine.recognizePdf(getApplicationContext(), cache, 30,
                        (cur, total) -> postUi(() -> setStatus(
                                "扫描件 OCR 第 " + cur + " / " + total + " 页…")));
                final File finalCache = cache;
                final String finalText = text;
                postUi(() -> {
                    ensureEditorView();
                    sourceFile = finalCache;
                    docNameView.setText(finalCache.getName());
                    applyEditorText(finalText, false);
                    setStatus("扫描件 OCR 完成 · " + finalText.length() + " 字符（共识别前 30 页内）");
                    enterEditor();
                    setBusy(false);
                });
            } catch (final Exception e) {
                if (cache != null) {
                    //noinspection ResultOfMethodCallIgnored
                    cache.delete();
                }
                postUi(() -> {
                    setStatus("扫描件 OCR 失败：" + e.getMessage());
                    toast("扫描件 OCR 失败：" + e.getMessage());
                    setBusy(false);
                });
            }
        }, "doc-pdf-ocr").start();
    }

    private void openLocalFile(final File file) {
        if (busy || file == null || !file.isFile()) return;
        setBusy(true);
        setStatus("正在打开 " + file.getName() + " …");
        new Thread(() -> {
            try {
                final String ext = OfficeDocumentToolkit.extension(file);
                String text;
                if (OcrEngine.isImageExtension(ext)) {
                    OcrEngine.OcrResult result = OcrEngine.recognizeDetailed(
                            getApplicationContext(), file, new OcrEngine.OcrOptions());
                    text = result.text;
                } else {
                    text = OfficeDocumentToolkit.extractText(file);
                    if (ext.equals("pdf") && text.trim().length() < 24) {
                        postUi(() -> setStatus("检测到扫描件 PDF，正在逐页 OCR…"));
                        text = OcrEngine.recognizePdf(getApplicationContext(), file, 30,
                                (cur, total) -> postUi(() -> setStatus(
                                        "扫描件 OCR 第 " + cur + " / " + total + " 页…")));
                    }
                }
                final String finalText = text;
                postUi(() -> {
                    ensureEditorView();
                    sourceFile = file;
                    docNameView.setText(file.getName());
                    applyEditorText(finalText, false);
                    lastLoadedText = finalText;
                    setStatus("已打开 " + file.getName() + " · " + finalText.length() + " 字符");
                    enterEditor();
                    setBusy(false);
                });
            } catch (final Exception e) {
                postUi(() -> {
                    setStatus("打开失败：" + e.getMessage());
                    toast("打开失败：" + e.getMessage());
                    setBusy(false);
                });
            }
        }, "doc-open-local").start();
    }

    private void postUi(Runnable action) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            action.run();
        });
    }

    /** 任务进行中锁定打开/替换/导出/功能区与编辑区，避免并发写同一文件或旧结果覆盖新内容。 */
    private void setBusy(boolean value) {
        busy = value;
        for (View view : lockableViews) {
            if (view == null) continue;
            view.setEnabled(!value);
            view.setAlpha(value ? 0.45f : 1f);
        }
        if (editor != null) editor.setEnabled(!value);
    }

    private void setStatus(String message) {
        String text = message == null ? "" : message;
        if (status != null) status.setText(text);
        if (homeStatus != null) homeStatus.setText(text);
    }

    private void scheduleAutosave() {
        mainHandler.removeCallbacks(autosaveTask);
        mainHandler.postDelayed(autosaveTask, 1400L);
    }

    private void saveDraft() {
        if (editor == null) return;
        String text = editor.getText().toString();
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (text.trim().isEmpty()) {
            prefs.edit().remove(KEY_DRAFT).remove(KEY_DRAFT_TIME).apply();
        } else {
            prefs.edit().putString(KEY_DRAFT, text)
                    .putLong(KEY_DRAFT_TIME, System.currentTimeMillis()).apply();
        }
    }

    // 生命周期由宿主 MainActivity 调用：onHostPause / onHostDestroy / handleBack。

    // ------------------------------------------------------------ Editor history & formatting
    private void applyEditorText(String text, boolean pushHistory) {
        if (pushHistory) pushUndoSnapshot(editor.getText().toString());
        suppressWatcher = true;
        editor.setText(text == null ? "" : text);
        editor.setSelection(editor.getText().length());
        suppressWatcher = false;
        String now = editor.getText().toString();
        lastTextSnapshot = now;
        pendingBefore = now;
        lastEditAt = 0L;
        refreshStats();
        scheduleAutosave();
        if (previewMode) renderPreview();
    }

    private void pushUndoSnapshot(String snapshot) {
        if (snapshot == null) snapshot = "";
        if (!undoStack.isEmpty() && undoStack.get(undoStack.size() - 1).equals(snapshot)) return;
        undoStack.add(snapshot);
        while (undoStack.size() > 40) undoStack.remove(0);
        redoStack.clear();
    }

    private void undo() {
        if (undoStack.isEmpty()) {
            toast("没有可撤销的操作");
            return;
        }
        redoStack.add(editor.getText().toString());
        String target = undoStack.remove(undoStack.size() - 1);
        applyEditorText(target, false);
        setStatus("已撤销");
    }

    private void redo() {
        if (redoStack.isEmpty()) {
            toast("没有可重做的操作");
            return;
        }
        undoStack.add(editor.getText().toString());
        String target = redoStack.remove(redoStack.size() - 1);
        applyEditorText(target, false);
        setStatus("已重做");
    }

    private void wrapSelection(String prefix, String suffix, String placeholder) {
        if (busy || editor == null) return;
        int start = Math.max(0, editor.getSelectionStart());
        int end = Math.max(0, editor.getSelectionEnd());
        if (start > end) { int t = start; start = end; end = t; }
        Editable text = editor.getText();
        String selected = text.subSequence(start, end).toString();
        String body = selected.isEmpty() ? placeholder : selected;
        String replacement = prefix + body + suffix;
        pushUndoSnapshot(text.toString());
        text.replace(start, end, replacement);
        int cursor = start + prefix.length() + body.length();
        editor.setSelection(Math.min(cursor, text.length()));
        setStatus("已插入格式：" + placeholder);
    }

    private void prefixLines(String prefix) {
        if (busy || editor == null) return;
        String all = editor.getText().toString();
        int start = Math.max(0, Math.min(all.length(), Math.min(editor.getSelectionStart(), editor.getSelectionEnd())));
        int end = Math.max(0, Math.min(all.length(), Math.max(editor.getSelectionStart(), editor.getSelectionEnd())));
        int lineStart = all.lastIndexOf('\n', Math.max(0, start - 1)) + 1;
        int lineEnd = all.indexOf('\n', end);
        if (lineEnd < 0) lineEnd = all.length();
        String block = all.substring(lineStart, lineEnd);
        if (block.isEmpty() && editor.getSelectionStart() == editor.getSelectionEnd()) {
            // 空文档时直接写入前缀
            insertTextAtCursor(prefix);
            return;
        }
        String[] lines = block.split("\n", -1);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) out.append('\n');
            String line = lines[i];
            if (line.startsWith(prefix)) out.append(line.substring(prefix.length()));
            else if (prefix.startsWith("#") && line.startsWith("#")) {
                int existing = 0;
                while (existing < line.length() && existing < 6 && line.charAt(existing) == '#') existing++;
                String rest = existing < line.length() && line.charAt(existing) == ' ' ? line.substring(existing + 1) : line.substring(existing);
                out.append(prefix).append(rest);
            } else {
                out.append(prefix).append(line);
            }
        }
        Editable editable = editor.getText();
        pushUndoSnapshot(all);
        editable.replace(lineStart, lineEnd, out.toString());
        editor.setSelection(Math.min(lineStart + out.length(), editable.length()));
        setStatus("已应用行前缀：" + prefix.trim());
    }

    private void prefixNumbered() {
        if (busy || editor == null) return;
        String all = editor.getText().toString();
        int start = Math.max(0, Math.min(editor.getSelectionStart(), editor.getSelectionEnd()));
        int end = Math.max(0, Math.max(editor.getSelectionStart(), editor.getSelectionEnd()));
        int lineStart = all.lastIndexOf('\n', Math.max(0, start - 1)) + 1;
        int lineEnd = all.indexOf('\n', end);
        if (lineEnd < 0) lineEnd = all.length();
        if (lineStart == lineEnd) {
            insertTextAtCursor("1. ");
            return;
        }
        String[] lines = all.substring(lineStart, lineEnd).split("\n", -1);
        StringBuilder out = new StringBuilder();
        int number = 1;
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) out.append('\n');
            String line = lines[i].replaceFirst("^\\s*\\d+[.)、]\\s+", "");
            out.append(number++).append(". ").append(line);
        }
        Editable editable = editor.getText();
        pushUndoSnapshot(all);
        editable.replace(lineStart, lineEnd, out.toString());
        editor.setSelection(Math.min(lineStart + out.length(), editable.length()));
        setStatus("已生成有序列表");
    }

    private void insertTextAtCursor(String insert) {
        if (busy || editor == null) return;
        Editable text = editor.getText();
        int start = Math.max(0, Math.min(editor.getSelectionStart(), editor.getSelectionEnd()));
        int end = Math.max(0, Math.max(editor.getSelectionStart(), editor.getSelectionEnd()));
        start = Math.min(start, text.length());
        end = Math.min(end, text.length());
        pushUndoSnapshot(text.toString());
        text.replace(start, end, insert);
        editor.setSelection(Math.min(start + insert.length(), text.length()));
    }

    private void insertTextBlock(String block) {
        if (busy || editor == null) return;
        Editable text = editor.getText();
        int at = Math.max(0, Math.min(editor.getSelectionStart(), text.length()));
        String prefix = "";
        if (at > 0 && text.charAt(at - 1) != '\n') prefix = "\n";
        pushUndoSnapshot(text.toString());
        text.insert(at, prefix + block);
        editor.setSelection(Math.min(at + prefix.length() + block.length(), text.length()));
        setStatus("已插入内容块");
    }

    private void insertCodeBlock() {
        if (busy || editor == null) return;
        Editable text = editor.getText();
        int start = Math.max(0, Math.min(editor.getSelectionStart(), editor.getSelectionEnd()));
        int end = Math.max(0, Math.max(editor.getSelectionStart(), editor.getSelectionEnd()));
        start = Math.min(start, text.length());
        end = Math.min(end, text.length());
        String selected = text.subSequence(start, end).toString();
        String body = selected.isEmpty() ? "在此输入代码或原文" : selected;
        String block = "```\n" + body + "\n```";
        pushUndoSnapshot(text.toString());
        text.replace(start, end, block);
        editor.setSelection(Math.min(start + block.length(), text.length()));
        setStatus("已插入代码块");
    }

    private void insertTable() {
        insertTextBlock("\n| 列 1 | 列 2 | 列 3 |\n| --- | --- | --- |\n| 内容 | 内容 | 内容 |\n");
        setStatus("已插入 3×3 表格模板，可直接修改单元格或粘贴数据");
    }

    private void prefixParagraphIndent() {
        if (busy || editor == null) return;
        String all = editor.getText().toString();
        int start = Math.max(0, Math.min(editor.getSelectionStart(), editor.getSelectionEnd()));
        int end = Math.max(0, Math.max(editor.getSelectionStart(), editor.getSelectionEnd()));
        int lineStart = all.lastIndexOf('\n', Math.max(0, start - 1)) + 1;
        int lineEnd = all.indexOf('\n', end);
        if (lineEnd < 0) lineEnd = all.length();
        String block = all.substring(lineStart, lineEnd);
        StringBuilder out = new StringBuilder();
        String[] lines = block.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) out.append('\n');
            String line = lines[i];
            out.append(line.startsWith("　　") ? line.substring(2) : "　　" + line);
        }
        Editable editable = editor.getText();
        pushUndoSnapshot(all);
        editable.replace(lineStart, lineEnd, out.toString());
        setStatus("已切换首行缩进（全角空格）");
    }

    private void smartFormat() {
        if (busy || editor == null) return;
        String raw = editor.getText().toString();
        if (raw.trim().isEmpty()) {
            toast("内容为空，无法排版");
            return;
        }
        String[] lines = raw.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        StringBuilder out = new StringBuilder();
        boolean inCode = false;
        boolean previousBlank = true;
        boolean previousHeading = false;
        for (String original : lines) {
            String line = original.replaceAll("[ \\t]+$", "");
            String trimmed = line.trim();
            if (trimmed.startsWith("```")) {
                inCode = !inCode;
                appendFormattedLine(out, line, true);
                previousBlank = false;
                previousHeading = false;
                continue;
            }
            if (inCode) {
                appendFormattedLine(out, line, true);
                previousBlank = line.isEmpty();
                previousHeading = false;
                continue;
            }
            if (trimmed.isEmpty()) {
                if (!previousBlank) out.append('\n');
                previousBlank = true;
                previousHeading = false;
                continue;
            }
            boolean heading = trimmed.matches("^#{1,6}\\s+.*");
            boolean list = trimmed.matches("^\\s*([-*+•]|\\d+[.)、])\\s+.*");
            boolean table = trimmed.contains("|") && trimmed.startsWith("|");
            if ((heading || table) && !previousBlank && out.length() > 0) out.append('\n');
            if (previousHeading && !previousBlank) out.append('\n');
            appendFormattedLine(out, line, true);
            previousBlank = false;
            previousHeading = heading;
            if (list && false) out.append('\n');
        }
        String formatted = out.toString().replaceAll("\\n{3,}", "\n\n").trim() + "\n";
        applyEditorText(formatted, true);
        setStatus("已一键排版：清理行尾空白、合并多余空行、规范标题/表格/列表间距");
    }

    private void appendFormattedLine(StringBuilder out, String line, boolean newline) {
        out.append(line);
        if (newline) out.append('\n');
    }

    private void removeEmptyLines() {
        if (busy || editor == null) return;
        String raw = editor.getText().toString().replace("\r\n", "\n");
        StringBuilder out = new StringBuilder();
        for (String line : raw.split("\n", -1)) {
            if (!line.trim().isEmpty()) out.append(line.trim()).append('\n');
        }
        applyEditorText(out.toString().trim() + "\n", true);
        setStatus("已清除空行");
    }

    private void convertToPlainText() {
        if (busy || editor == null) return;
        String raw = editor.getText().toString();
        if (raw.trim().isEmpty()) {
            toast("内容为空");
            return;
        }
        String plain = RichTextMarkup.toPlainText(raw);
        applyEditorText(plain, true);
        if (previewMode) renderPreview();
        setStatus("已转换为纯文本（移除 Markdown 富文本标记）");
    }

    private void changeFontSize(int delta) {
        editorFontSize = Math.max(11, Math.min(24, editorFontSize + delta));
        editor.setTextSize(TypedValue.COMPLEX_UNIT_SP, editorFontSize);
        setStatus("编辑区字号：" + editorFontSize + " sp");
    }

    private void resetFontSize() {
        editorFontSize = 15;
        editor.setTextSize(TypedValue.COMPLEX_UNIT_SP, editorFontSize);
        setStatus("编辑区字号已重置为 15 sp");
    }

    // ------------------------------------------------------------ Preview
    private void togglePreview() {
        if (busy) return;
        if (previewMode) {
            resetPreviewState();
            rebuildRibbonActions();
            setStatus("已关闭实时预览，返回编辑模式");
            return;
        }
        if (editor == null) return;
        String markup = editor.getText().toString();
        if (markup.trim().isEmpty()) {
            toast("内容为空，无法预览");
            return;
        }
        previewMode = true;
        fullPreview = false;
        lastPreviewMarkup = "";
        previewScrollY = 0;
        if (previewHeader != null) previewHeader.setVisibility(View.VISIBLE);
        if (previewButton != null) previewButton.setText("关闭预览");
        applyPreviewLayout();
        renderPreview(true);
        rebuildRibbonActions();
        setStatus("实时预览已开启 · 编辑时自动刷新，排版与导出的 DOCX / PDF / HTML 一致");
    }

    private void toggleFullPreview() {
        if (busy) return;
        if (!previewMode) {
            if (editor == null || editor.getText().toString().trim().isEmpty()) {
                toast("内容为空，无法预览");
                return;
            }
            previewMode = true;
            lastPreviewMarkup = "";
            previewScrollY = 0;
            if (previewHeader != null) previewHeader.setVisibility(View.VISIBLE);
            if (previewButton != null) previewButton.setText("关闭预览");
        }
        fullPreview = !fullPreview;
        applyPreviewLayout();
        renderPreview(true);
        rebuildRibbonActions();
        setStatus(fullPreview ? "全屏预览 · 内容修改后自动刷新" : "分屏实时预览 · 编辑内容自动刷新");
    }

    private void renderPreview() {
        renderPreview(false);
    }

    private void renderPreview(boolean force) {
        if (previewWeb == null || editor == null) return;
        String markup = editor.getText().toString();
        if (!force && markup.equals(lastPreviewMarkup)) return;
        lastPreviewMarkup = markup;
        previewScrollY = previewWeb.getScrollY();
        String[] parts = RichTextMarkup.splitTitleAndBody(markup);
        String title = parts[0].trim().isEmpty() ? displayTitleFallback() : parts[0].trim();
        String html = RichTextMarkup.toStandaloneHtml(title, markup);
        previewWeb.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
    }

    private String displayTitleFallback() {
        if (docNameView != null && docNameView.getText() != null && !docNameView.getText().toString().trim().isEmpty()) {
            String name = docNameView.getText().toString();
            int dot = name.lastIndexOf('.');
            if (dot > 0) name = name.substring(0, dot);
            if (!name.trim().isEmpty()) return name.trim();
        }
        return "Omni 文档";
    }

    // ------------------------------------------------------------ Find & replace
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
            applyEditorText(after, true);
            lastLoadedText = after;
            setStatus(count == 0 ? "未找到匹配内容（文本模式）"
                    : "已替换 " + count + " 处（文本模式）");
        }
    }

    private void replaceInArchive(final File source, final String ext,
                                  final String find, final String replace) {
        if (busy) return;
        setBusy(true);
        setStatus("正在保留原格式替换…");
        new Thread(() -> {
            File out = outputFile("edited_" + System.currentTimeMillis() + "." + ext);
            try {
                int count = OfficeDocumentToolkit.replaceTextInArchive(source, out, find, replace);
                final String text = OfficeDocumentToolkit.extractText(out);
                postUi(() -> {
                    ensureEditorView();
                    sourceFile = out;
                    lastLoadedText = text;
                    docNameView.setText(out.getName());
                    applyEditorText(text, false);
                    setStatus("已替换 " + count + " 处并保留原格式 → " + out.getName());
                    setBusy(false);
                });
            } catch (final Exception e) {
                //noinspection ResultOfMethodCallIgnored
                out.delete();
                postUi(() -> {
                    setStatus("替换失败：" + e.getMessage());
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

    // ------------------------------------------------------------ Export
    private void exportDocx() {
        if (busy) return;
        final String text = editor.getText().toString();
        if (text.trim().isEmpty()) {
            toast("内容为空，无法导出");
            return;
        }
        final String fallbackTitle = displayTitleFallback();
        setBusy(true);
        setStatus("正在生成 DOCX（含标题、表格、样式与页脚页码）…");
        new Thread(() -> {
            try {
                String[] parts = RichTextMarkup.splitTitleAndBody(text);
                String title = parts[0].trim();
                String body = parts[1];
                if (title.isEmpty()) title = fallbackTitle;
                if (body.trim().isEmpty()) body = text;
                final File out = outputFile("wps_" + stamp() + ".docx");
                OfficeDocumentToolkit.writeDocx(out, title, body);
                final String message = "已导出 DOCX：" + out.getAbsolutePath();
                postUi(() -> {
                    setStatus(message);
                    toast("已导出 DOCX");
                    setBusy(false);
                });
            } catch (final Exception e) {
                postUi(() -> {
                    setStatus("导出 DOCX 失败：" + e.getMessage());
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
        setStatus("正在生成 XLSX（表格样式、冻结首行与公式）…");
        new Thread(() -> {
            try {
                final File out = outputFile("wps_" + stamp() + ".xlsx");
                OfficeDocumentToolkit.writeXlsx(out, text);
                final String message = "已导出 XLSX：" + out.getAbsolutePath();
                postUi(() -> {
                    setStatus(message);
                    toast("已导出 XLSX");
                    setBusy(false);
                });
            } catch (final Exception e) {
                postUi(() -> {
                    setStatus("导出 XLSX 失败：" + e.getMessage());
                    setBusy(false);
                });
            }
        }, "doc-export-xlsx").start();
    }

    private void exportPdf() {
        if (busy) return;
        final String text = editor.getText().toString();
        if (text.trim().isEmpty()) {
            toast("内容为空，无法导出");
            return;
        }
        final String fallbackTitle = displayTitleFallback();
        setBusy(true);
        setStatus("正在按 A4 排版 PDF（标题、列表、表格、页眉页脚）…");
        new Thread(() -> {
            try {
                String[] parts = RichTextMarkup.splitTitleAndBody(text);
                String title = parts[0].trim();
                String body = parts[1];
                if (title.isEmpty()) title = fallbackTitle;
                if (body.trim().isEmpty()) body = text;
                final File out = outputFile("wps_" + stamp() + ".pdf");
                DocumentPdfWriter.Result result = DocumentPdfWriter.writePdf(out, title, body, docFont);
                final String message = "已导出 PDF：" + out.getAbsolutePath() + "（" + result.pages + " 页）";
                postUi(() -> {
                    setStatus(message);
                    toast("已导出 PDF · " + result.pages + " 页");
                    setBusy(false);
                });
            } catch (final Exception e) {
                postUi(() -> {
                    setStatus("导出 PDF 失败：" + e.getMessage());
                    setBusy(false);
                });
            }
        }, "doc-export-pdf").start();
    }

    private void exportHtml() {
        if (busy) return;
        final String text = editor.getText().toString();
        if (text.trim().isEmpty()) {
            toast("内容为空，无法导出");
            return;
        }
        final String fallbackTitle = displayTitleFallback();
        setBusy(true);
        setStatus("正在生成 HTML（可在浏览器打开或打印）…");
        new Thread(() -> {
            try {
                String[] parts = RichTextMarkup.splitTitleAndBody(text);
                String title = parts[0].trim().isEmpty() ? fallbackTitle : parts[0].trim();
                final File out = outputFile("wps_" + stamp() + ".html");
                OfficeDocumentToolkit.writeText(out, RichTextMarkup.toStandaloneHtml(title, text));
                final String message = "已导出 HTML：" + out.getAbsolutePath();
                postUi(() -> {
                    setStatus(message);
                    toast("已导出 HTML");
                    setBusy(false);
                });
            } catch (final Exception e) {
                postUi(() -> {
                    setStatus("导出 HTML 失败：" + e.getMessage());
                    setBusy(false);
                });
            }
        }, "doc-export-html").start();
    }

    private void exportTxt() {
        if (busy) return;
        final String text = editor.getText().toString();
        if (text.trim().isEmpty()) {
            toast("内容为空，无法导出");
            return;
        }
        setBusy(true);
        setStatus("正在按 38 字宽排版 TXT…");
        new Thread(() -> {
            try {
                String plain = RichTextMarkup.toPlainText(text);
                String formatted = DocumentFormatter.formatPlainText(plain, 38);
                final File out = outputFile("wps_" + stamp() + ".txt");
                OfficeDocumentToolkit.writeText(out, formatted);
                final String message = "已导出排版 TXT：" + out.getAbsolutePath();
                postUi(() -> {
                    setStatus(message);
                    setBusy(false);
                });
            } catch (final Exception e) {
                postUi(() -> {
                    setStatus("导出 TXT 失败：" + e.getMessage());
                    setBusy(false);
                });
            }
        }, "doc-export-txt").start();
    }

    private void exportCsv() {
        if (busy) return;
        final String text = editor.getText().toString();
        if (text.trim().isEmpty()) {
            toast("内容为空，无法导出");
            return;
        }
        setBusy(true);
        setStatus("正在生成 CSV（支持 Markdown 表格与 TSV/CSV 转存）…");
        new Thread(() -> {
            try {
                final File out = outputFile("wps_" + stamp() + ".csv");
                OfficeDocumentToolkit.writeCsv(out, text);
                final String message = "已导出 CSV：" + out.getAbsolutePath();
                postUi(() -> {
                    setStatus(message);
                    toast("已导出 CSV");
                    setBusy(false);
                });
            } catch (final Exception e) {
                postUi(() -> {
                    setStatus("导出 CSV 失败：" + e.getMessage());
                    setBusy(false);
                });
            }
        }, "doc-export-csv").start();
    }

    private void showStatsDialog() {
        String raw = editor.getText().toString();
        String plain = RichTextMarkup.toPlainText(raw);
        OfficeDocumentToolkit.Stats stats = OfficeDocumentToolkit.stats(plain);
        int pages = RichTextMarkup.estimatePages(raw);
        int blocks = RichTextMarkup.parse(raw).size();
        new AlertDialog.Builder(this)
                .setTitle("文档统计")
                .setMessage("字符数：" + stats.chars + "\n词数：" + stats.words
                        + "\n段落数：" + stats.paragraphs + "\n行数：" + stats.lines
                        + "\n内容块：" + blocks + "\n预计 PDF 页数：" + pages
                        + "\n编辑区字号：" + editorFontSize + " sp")
                .setPositiveButton("关闭", null)
                .show();
    }

    private void refreshStats() {
        if (editor == null || info == null) return;
        String raw = editor.getText().toString();
        OfficeDocumentToolkit.Stats stats = OfficeDocumentToolkit.stats(RichTextMarkup.toPlainText(raw));
        int pages = RichTextMarkup.estimatePages(raw);
        info.setText("字数：" + stats.chars + " · 词数：" + stats.words
                + " · 段落：" + stats.paragraphs + " · 行数：" + stats.lines
                + " · 预计：" + pages + " 页");
    }

    private File outputDir() {
        File base = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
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

    private static String formatTime(long time) {
        if (time <= 0) return "未知时间";
        return new SimpleDateFormat("MM-dd HH:mm", Locale.ROOT).format(new Date(time));
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024f);
        return String.format(Locale.ROOT, "%.2f MB", bytes / (1024f * 1024f));
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
