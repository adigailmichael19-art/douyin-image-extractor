package com.douyin.extractor;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {

    static final int TAB_EXTRACT = 0;
    static final int TAB_GALLERY = 1;
    static final int TAB_SETTINGS = 2;
    static final int TAB_FILES = 3;
    static final int TAB_VIDEOS = 4;
    /** 虚拟主入口：资源库（内部恢复上次的图库/视频库/文件子页）。 */
    static final int TAB_LIBRARY = 5;
    /** 1.12 工具箱：原右下角工具按钮整合为底部第四个主入口。 */
    static final int TAB_TOOLBOX = 6;

    /** Every panel that takes part in tab transitions. */
    private static final int[] RESET_TABS = {
            TAB_EXTRACT, TAB_GALLERY, TAB_VIDEOS, TAB_FILES, TAB_SETTINGS, TAB_LIBRARY, TAB_TOOLBOX,
    };

    private static final int REQUEST_PDF_IMAGES = 1001;
    private static final int REQUEST_STORAGE = 1002;
    static final int REQUEST_FILES_STORAGE = 1003;
    static final int REQUEST_DELETE_MEDIA = 1004;
    private static final String GALLERY_ALBUM = "DouyinExtractor";
    static final String REPO_URL = "https://github.com/adigailmichael19-art/douyin-image-extractor";
    private static final Pattern URL_PATTERN =
            Pattern.compile("https?://[^\\s，。；、“”‘’）)】]+");

    /** Test seam: points the extractor at a local mock of the Douyin endpoints. */
    static volatile Extractor.Config extractorConfigOverride;
    /** Test seam: points the Bilibili adapter at a local mock API server. */
    static volatile BilibiliAdapter.Config bilibiliConfigOverride;

    private EditText linksInput;
    private EditText cookieInput;
    private CheckBox downloadVideo;
    private CheckBox selectiveDownload;
    private CheckBox downloadMusic;
    private Button extractButton;
    private Button pauseButton;
    private Button stopButton;
    private Button queueClearButton;
    private View queueCard;
    private String lastQueueSignature = "";
    private int lastQueueCount = 0;
    private Button concurrencyCapButton;
    private Button accountPagesButton;
    private TextView queueSummary;
    private TextView queueEmpty;
    private LinearLayout queueList;
    private Button clearButton;
    private Button pasteButton;
    private Button clearInputButton;
    private TextView clipboardHint;
    private View advancedPanel;
    private TextView advancedArrow;
    private TextView logView;
    private TextView statusView;
    private TextView platformHint;
    private PlatformWheelView platformWheel;
    private String selectedPlatformId = ContentItem.PLATFORM_DOUYIN;
    private boolean syncingWheelSelection;
    private TextView progressPercent;
    private ProgressBar progress;

    private View panelExtract;
    private View panelGallery;
    private View panelSettings;
    private View panelFiles;
    private View panelVideos;
    private View panelLibrary;
    private View panelToolbox;
    private View tabExtract;
    private View tabGallery;
    private View tabLibrary;
    private View tabSettings;
    private View tabFiles;
    private View tabVideos;
    private View tabToolbox;
    private TextView tabExtractLabel;
    private TextView tabGalleryLabel;
    private TextView tabLibraryLabel;
    private TextView tabSettingsLabel;
    private TextView tabFilesLabel;
    private TextView tabVideosLabel;
    private TextView tabToolboxLabel;
    private ImageView tabExtractIcon;
    private ImageView tabGalleryIcon;
    private ImageView tabLibraryIcon;
    private ImageView tabSettingsIcon;
    private ImageView tabFilesIcon;
    private ImageView tabVideosIcon;
    private ImageView tabToolboxIcon;
    private TextView librarySummary;
    private View librarySegment;
    private View librarySegmentIndicator;
    private View librarySegmentItems;
    private ValueAnimator segmentIndicatorAnimator;
    private float segmentIndicatorTargetX = Float.NaN;
    private boolean segmentPendingRetry;
    private int lastLibraryTab = TAB_GALLERY;
    private int currentTab = TAB_EXTRACT;
    private boolean tabsInitialised;
    private View contentRoot;
    private View bottomDock;
    private View tabIndicator;
    /** 1.13：顶部三页内嵌于同一 Activity，同一个顶栏 + 同一个窗口内直接切换内容视图。 */
    static final long SECTION_FADE_MS = 110L;
    private TopSectionBar topBar;
    private FrameLayout sectionHost;
    private FrameLayout sectionDocumentsHost;
    private FrameLayout sectionCommentsHost;
    private DocumentToolsSection documentsSection;
    private CommentAnalysisSection commentsSection;
    private View documentsView;
    private View commentsView;
    private int activeSection = TopSectionBar.SECTION_EXTRACT;
    private boolean sectionsPrewarmed;
    private ValueAnimator tabIndicatorAnimator;
    private float tabIndicatorTargetX = Float.NaN;

    private SpeedTuner speedTuner;
    private SpeedStore speedStore;
    private TextView speedStatus;
    private ShareSheet shareSheet;

    private CheckBox clipboardSwitch;

    private AppSettings settings;
    private GalleryController gallery;
    private FileManagerController files;
    private VideoLibraryController videos;
    private CacheController cache;
    private HistoryController history;
    private UpdateController update;
    private ToolboxController tools;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Thread worker;
    private volatile Extractor extractor;
    private volatile boolean stopRequested;
    private volatile boolean pauseRequested;
    private volatile boolean extractionWorking;
    private final TaskQueue taskQueue = new TaskQueue();
    private volatile ImageSelectionSheet imageSelectionSheet;
    private final Object selectionLock = new Object();
    private SelectionResponse pendingSelection;
    private List<Uri> pendingImages = new ArrayList<>();
    private final List<Uri> publishedUris = new ArrayList<>();
    private volatile Uri firstPublishedUri;
    private volatile boolean firstPublishedIsVideo;
    private boolean storageChecked;
    private boolean pendingStart;
    private volatile File lastSaveDir;
    private String lastClipboardText = "";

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

    File docDirectory() {
        File base = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if (base == null) {
            base = getFilesDir();
        }
        return new File(base, "douyin_docs");
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (BuildConfig.DEBUG) {
            // Debug-only on-device WebView inspection; release keeps it off.
            WebView.setWebContentsDebuggingEnabled(true);
        }
        setContentView(R.layout.activity_main);
        // 1.12：后台预加载 8MB 离线字体，顶部切到文档工具/评论区时不再卡首帧。
        OmniFonts.preload(getApplicationContext());
        settings = AppSettings.from(this);
        contentRoot = findViewById(R.id.content_root);
        bottomDock = findViewById(R.id.bottom_dock);
        sectionHost = findViewById(R.id.section_host);
        sectionDocumentsHost = findViewById(R.id.section_documents);
        sectionCommentsHost = findViewById(R.id.section_comments);
        topBar = findViewById(R.id.top_section_bar);
        if (topBar != null) {
            topBar.setActiveSection(TopSectionBar.SECTION_EXTRACT);
            topBar.setOnSectionClickListener(this::onTopSectionClicked);
        }
        if (sectionHost != null) {
            // 首帧完成后再预热另外两页，避开启动帧；用户点得更快时 onTopSectionClicked 会立即构建。
            sectionHost.postDelayed(this::prewarmSections, 220L);
        }
        tabIndicator = findViewById(R.id.tab_indicator);
        applyRoundOutline(bottomDock, 24f);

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
        selectiveDownload = findViewById(R.id.selective_download);
        selectiveDownload.setChecked(settings.selectiveDownload());
        selectiveDownload.setOnCheckedChangeListener(
                (button, checked) -> settings.setSelectiveDownload(checked));
        downloadMusic = findViewById(R.id.download_music);
        downloadMusic.setChecked(settings.downloadMusic());
        downloadMusic.setOnCheckedChangeListener(
                (button, checked) -> settings.setDownloadMusic(checked));
        extractButton = findViewById(R.id.extract_button);
        pauseButton = findViewById(R.id.pause_button);
        stopButton = findViewById(R.id.stop_button);
        queueClearButton = findViewById(R.id.queue_clear_button);
        queueCard = findViewById(R.id.queue_card);
        queueSummary = findViewById(R.id.queue_summary);
        queueEmpty = findViewById(R.id.queue_empty);
        queueList = findViewById(R.id.queue_list);
        concurrencyCapButton = findViewById(R.id.concurrency_cap_button);
        accountPagesButton = findViewById(R.id.account_pages_button);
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
        platformHint = findViewById(R.id.platform_capability_hint);
        platformWheel = findViewById(R.id.platform_wheel);
        bindPlatformWheel();

        panelExtract = findViewById(R.id.panel_extract);
        panelGallery = findViewById(R.id.panel_gallery);
        panelSettings = findViewById(R.id.panel_settings);
        panelFiles = findViewById(R.id.panel_files);
        panelVideos = findViewById(R.id.panel_videos);
        panelLibrary = findViewById(R.id.panel_library);
        panelToolbox = findViewById(R.id.panel_toolbox);
        tabExtract = findViewById(R.id.tab_extract);
        tabGallery = findViewById(R.id.tab_gallery);
        tabLibrary = findViewById(R.id.tab_library);
        tabSettings = findViewById(R.id.tab_settings);
        tabFiles = findViewById(R.id.tab_files);
        tabVideos = findViewById(R.id.tab_videos);
        tabToolbox = findViewById(R.id.tab_toolbox);
        tabExtractLabel = findViewById(R.id.tab_extract_label);
        tabGalleryLabel = findViewById(R.id.tab_gallery_label);
        tabLibraryLabel = findViewById(R.id.tab_library_label);
        tabSettingsLabel = findViewById(R.id.tab_settings_label);
        tabFilesLabel = findViewById(R.id.tab_files_label);
        tabVideosLabel = findViewById(R.id.tab_videos_label);
        tabToolboxLabel = findViewById(R.id.tab_toolbox_label);
        tabExtractIcon = findViewById(R.id.tab_extract_icon);
        tabGalleryIcon = findViewById(R.id.tab_gallery_icon);
        tabLibraryIcon = findViewById(R.id.tab_library_icon);
        tabSettingsIcon = findViewById(R.id.tab_settings_icon);
        tabFilesIcon = findViewById(R.id.tab_files_icon);
        tabVideosIcon = findViewById(R.id.tab_videos_icon);
        tabToolboxIcon = findViewById(R.id.tab_toolbox_icon);
        librarySummary = findViewById(R.id.library_summary);
        librarySegment = findViewById(R.id.library_segment);
        librarySegmentIndicator = findViewById(R.id.library_segment_indicator);
        librarySegmentItems = findViewById(R.id.library_segment_items);
        speedStatus = findViewById(R.id.speed_status);

        clipboardSwitch = findViewById(R.id.clipboard_switch);
        speedStore = new SpeedStore(this);
        speedTuner = speedStore.load();

        gallery = new GalleryController(this, panelGallery);
        files = new FileManagerController(this, panelFiles);
        videos = new VideoLibraryController(this, panelVideos);
        cache = new CacheController(this, panelSettings);
        HistoryStore historyStore = new HistoryStore(this);
        history = new HistoryController(this, historyStore.load(), historyStore);
        update = new UpdateController(this, panelSettings);
        // 1.12：原右下角浮钮与底部弹出的工具面板整合为常驻「工具箱」页签。
        tools = new ToolboxController(this, panelToolbox);

        extractButton.setOnClickListener(v -> startExtraction());
        pauseButton.setOnClickListener(v -> togglePause());
        stopButton.setOnClickListener(v -> stopExtraction());
        if (queueClearButton != null) {
            queueClearButton.setOnClickListener(v -> clearFinishedQueue());
        }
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

        tabExtract.setOnClickListener(v -> showTab(TAB_EXTRACT));
        tabLibrary.setOnClickListener(v -> showTab(lastLibraryTab));
        tabGallery.setOnClickListener(v -> showTab(TAB_GALLERY));
        tabVideos.setOnClickListener(v -> showTab(TAB_VIDEOS));
        tabFiles.setOnClickListener(v -> showTab(TAB_FILES));
        tabSettings.setOnClickListener(v -> showTab(TAB_SETTINGS));
        tabToolbox.setOnClickListener(v -> showTab(TAB_TOOLBOX));
        View libraryRefresh = findViewById(R.id.library_refresh);
        if (libraryRefresh != null) {
            libraryRefresh.setOnClickListener(v -> refreshLibraryAll());
        }

        bindSettings();
        refreshSpeedStatus();
        renderQueue();
        showTab(TAB_EXTRACT);
        handleIncomingIntent(getIntent());
    }

    /** 1.02 轮盘平台选择与链接自动识别联动：页面只监听统一 PlatformApp 模型。 */
    private void bindPlatformWheel() {
        if (platformWheel == null) return;
        platformWheel.setPlatforms(PlatformApp.wheelApps());
        platformWheel.setOnPlatformSelectedListener((app, byUser) -> {
            if (app == null) return;
            selectedPlatformId = app.id;
            updatePlatformHint(app);
        });
        linksInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (syncingWheelSelection || s == null) return;
                String text = s.toString().trim();
                if (text.isEmpty()) return;
                String detected = PlatformRegistry.detectPlatform(text);
                if (detected == null || detected.isEmpty()) return;
                PlatformApp app = PlatformApp.forId(detected);
                if (!app.id.equals(selectedPlatformId)) {
                    syncingWheelSelection = true;
                    selectedPlatformId = app.id;
                    platformWheel.selectPlatform(app.id, true);
                    updatePlatformHint(app);
                    syncingWheelSelection = false;
                }
            }
        });
        PlatformApp initial = PlatformApp.forId(selectedPlatformId);
        platformWheel.selectPlatform(initial.id, false);
        updatePlatformHint(initial);
    }

    private void updatePlatformHint(PlatformApp app) {
        if (platformHint == null || app == null) return;
        platformHint.setText(app.hint + "\n示例：" + app.example
                + "\n仅处理你有权访问和保存的公开内容，保留作者与原始链接，请遵守平台规则与版权要求。");
    }

    private void bindSettings() {
        clipboardSwitch.setChecked(settings.clipboardAutoFill());
        ((TextView) findViewById(R.id.about_version)).setText(
                getString(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE));
        findViewById(R.id.about_repo).setOnClickListener(v ->
                BrowserActivity.open(this, REPO_URL));

        clipboardSwitch.setOnCheckedChangeListener((button, checked) -> {
            settings.setClipboardAutoFill(checked);
            if (!checked) {
                clipboardHint.setVisibility(View.GONE);
            }
        });

        updateExtractionSettingLabels();
        if (concurrencyCapButton != null) {
            concurrencyCapButton.setOnClickListener(v -> {
                int next = settings.nextConcurrencyCap();
                settings.setConcurrencyCap(next);
                updateExtractionSettingLabels();
                Toast.makeText(this, getString(R.string.concurrency_cap_changed, next),
                        Toast.LENGTH_SHORT).show();
            });
        }
        if (accountPagesButton != null) {
            accountPagesButton.setOnClickListener(v -> {
                int current = settings.accountMaxPages();
                int next = current == 1 ? 3 : (current == 3 ? 5 : 1);
                settings.setAccountMaxPages(next);
                updateExtractionSettingLabels();
                Toast.makeText(this, getString(R.string.account_pages_changed, next),
                        Toast.LENGTH_SHORT).show();
            });
        }
    }

    private void updateExtractionSettingLabels() {
        if (concurrencyCapButton != null) {
            concurrencyCapButton.setText(getString(R.string.concurrency_cap,
                    settings.concurrencyCap()));
        }
        if (accountPagesButton != null) {
            accountPagesButton.setText(getString(R.string.account_pages,
                    settings.accountMaxPages()));
        }
    }

    private void applyRoundOutline(View view, final float radiusDp) {
        if (view == null) {
            return;
        }
        view.setClipToOutline(true);
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View target, Outline outline) {
                outline.setRoundRect(0, 0, target.getWidth(), target.getHeight(),
                        radiusDp * getResources().getDisplayMetrics().density);
            }
        });
    }

    // ------------------------------------------------------------ 1.13 顶部三页：单 Activity 内嵌切换
    private void onTopSectionClicked(int section) {
        if (section == activeSection) {
            if (section == TopSectionBar.SECTION_EXTRACT) {
                if (currentTab != TAB_EXTRACT) showTab(TAB_EXTRACT);
            } else if (section == TopSectionBar.SECTION_DOCUMENTS && documentsSection != null) {
                documentsSection.handleTopReselect();
            }
            return;
        }
        switchTopSection(section, true);
    }

    /** 首帧后的空闲预热：文档工具先建，评论区隔一帧再建，两次都只占用很短的 UI 线程时间。 */
    void prewarmSections() {
        if (sectionsPrewarmed || isFinishing() || isDestroyed()) return;
        sectionsPrewarmed = true;
        ensureDocumentsSection();
        if (sectionHost != null) {
            sectionHost.postDelayed(this::ensureCommentsSection, 140L);
        } else {
            ensureCommentsSection();
        }
    }

    private void ensureDocumentsSection() {
        if (documentsSection != null || sectionDocumentsHost == null) return;
        documentsSection = new DocumentToolsSection(this,
                () -> switchTopSection(TopSectionBar.SECTION_EXTRACT, true));
        documentsView = documentsSection.createView();
        sectionDocumentsHost.addView(documentsView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void ensureCommentsSection() {
        if (commentsSection != null || sectionCommentsHost == null) return;
        commentsSection = new CommentAnalysisSection(this,
                () -> switchTopSection(TopSectionBar.SECTION_EXTRACT, true));
        commentsView = commentsSection.createView();
        sectionCommentsHost.addView(commentsView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** 在同一个 Activity / 同一个顶栏下切换三页：零 Activity 启动、零窗口转场、零页面重建。 */
    void switchTopSection(int section, boolean animate) {
        if (section < 0 || section >= TopSectionBar.SECTION_COUNT) {
            section = TopSectionBar.SECTION_EXTRACT;
        }
        if (section == activeSection) {
            if (topBar != null) topBar.setActiveSection(section, false);
            return;
        }
        int previous = activeSection;
        activeSection = section;
        if (previous == TopSectionBar.SECTION_DOCUMENTS && documentsSection != null) {
            documentsSection.onHostPause();
        } else if (previous == TopSectionBar.SECTION_COMMENTS && commentsSection != null) {
            commentsSection.onHostPause();
        }
        if (section == TopSectionBar.SECTION_DOCUMENTS) {
            ensureDocumentsSection();
        } else if (section == TopSectionBar.SECTION_COMMENTS) {
            ensureCommentsSection();
        }
        if (topBar != null) topBar.setActiveSection(section, animate);
        if (bottomDock != null) {
            bottomDock.setVisibility(section == TopSectionBar.SECTION_EXTRACT ? View.VISIBLE : View.GONE);
        }
        View target = sectionView(section);
        View current = sectionView(previous);
        showSectionView(current, target, section > previous, animate);
        if (section == TopSectionBar.SECTION_COMMENTS && commentsSection != null) {
            commentsSection.onHostResume();
        }
    }

    private View sectionView(int section) {
        if (section == TopSectionBar.SECTION_DOCUMENTS) return sectionDocumentsHost;
        if (section == TopSectionBar.SECTION_COMMENTS) return sectionCommentsHost;
        return contentRoot;
    }

    private void showSectionView(View current, View target, boolean forward, boolean animate) {
        if (target == null) return;
        target.animate().cancel();
        if (current != null && current != target) {
            current.animate().cancel();
            current.setVisibility(View.GONE);
        }
        target.setVisibility(View.VISIBLE);
        if (!animate) {
            target.setAlpha(1f);
            target.setTranslationX(0f);
            return;
        }
        float offset = (forward ? 1f : -1f) * getResources().getDisplayMetrics().density * 10f;
        target.setAlpha(0.35f);
        target.setTranslationX(offset);
        target.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(SECTION_FADE_MS)
                .setInterpolator(new DecelerateInterpolator(1.8f))
                .start();
    }

    void showTab(int index) {
        if (index == TAB_LIBRARY) {
            index = lastLibraryTab;
        }
        boolean animate = tabsInitialised && index != currentTab;
        int previous = currentTab;
        tabsInitialised = true;
        currentTab = index;
        if (isLibraryTab(index)) {
            lastLibraryTab = index;
        }
        boolean inLibrary = isLibraryTab(index);
        panelExtract.setVisibility(index == TAB_EXTRACT ? View.VISIBLE : View.GONE);
        panelSettings.setVisibility(index == TAB_SETTINGS ? View.VISIBLE : View.GONE);
        panelLibrary.setVisibility(inLibrary ? View.VISIBLE : View.GONE);
        panelToolbox.setVisibility(index == TAB_TOOLBOX ? View.VISIBLE : View.GONE);
        panelGallery.setVisibility(index == TAB_GALLERY ? View.VISIBLE : View.GONE);
        panelVideos.setVisibility(index == TAB_VIDEOS ? View.VISIBLE : View.GONE);
        panelFiles.setVisibility(index == TAB_FILES ? View.VISIBLE : View.GONE);
        styleTab(tabExtract, tabExtractLabel, tabExtractIcon, index == TAB_EXTRACT);
        styleTab(tabLibrary, tabLibraryLabel, tabLibraryIcon, inLibrary);
        styleTab(tabSettings, tabSettingsLabel, tabSettingsIcon, index == TAB_SETTINGS);
        styleTab(tabToolbox, tabToolboxLabel, tabToolboxIcon, index == TAB_TOOLBOX);
        styleTab(tabGallery, tabGalleryLabel, tabGalleryIcon, index == TAB_GALLERY);
        styleTab(tabVideos, tabVideosLabel, tabVideosIcon, index == TAB_VIDEOS);
        styleTab(tabFiles, tabFilesLabel, tabFilesIcon, index == TAB_FILES);
        if (index == TAB_GALLERY) {
            gallery.refresh();
        } else if (index == TAB_FILES) {
            files.onShown();
        } else if (index == TAB_VIDEOS) {
            videos.onShown();
        } else if (index == TAB_SETTINGS) {
            cache.onShown();
            refreshSpeedStatus();
        }
        if (inLibrary) {
            updateLibrarySummary();
        }
        animateTabChange(previous, index, animate);
        boolean mainChanged = mainTabOf(previous) != mainTabOf(index);
        updateTabIndicator(animate && mainChanged);
        boolean librarySubChanged = isLibraryTab(previous) && isLibraryTab(index);
        updateSegmentIndicator(animate && librarySubChanged);
    }

    private static boolean isLibraryTab(int index) {
        return index == TAB_GALLERY || index == TAB_VIDEOS || index == TAB_FILES;
    }

    /** Maps a panel index to the primary bottom-dock entry that owns it. */
    private static int mainTabOf(int index) {
        if (isLibraryTab(index)) {
            return TAB_LIBRARY;
        }
        if (index == TAB_SETTINGS) return TAB_SETTINGS;
        if (index == TAB_TOOLBOX) return TAB_TOOLBOX;
        return TAB_EXTRACT;
    }

    private View tabForTab(int index) {
        switch (mainTabOf(index)) {
            case TAB_LIBRARY:
                return tabLibrary;
            case TAB_SETTINGS:
                return tabSettings;
            case TAB_TOOLBOX:
                return tabToolbox;
            default:
                return tabExtract;
        }
    }

    private View segmentForTab(int index) {
        switch (index) {
            case TAB_GALLERY:
                return tabGallery;
            case TAB_VIDEOS:
                return tabVideos;
            case TAB_FILES:
                return tabFiles;
            default:
                return null;
        }
    }

    void refreshLibraryAll() {
        if (gallery != null) {
            gallery.refresh();
        }
        if (videos != null) {
            videos.refresh();
        }
        if (files != null) {
            files.refresh();
        }
        updateLibrarySummary();
    }

    void updateLibrarySummary() {
        if (librarySummary == null) {
            return;
        }
        int works = gallery == null ? 0 : gallery.totalWorkCount();
        int videoCount = Math.max(
                videos == null ? 0 : videos.totalEntryCount(),
                gallery == null ? 0 : gallery.totalVideoCount());
        int fileCount = files == null ? 0 : files.totalEntryCount();
        // Gallery bytes already include the downloaded MP4 files, so the video
        // library's bytes are not added again; only the separate file outputs
        // (PDFs and album copies) add to the total.
        long bytes = 0;
        if (gallery != null) {
            bytes += gallery.totalBytes();
        }
        if (files != null) {
            bytes += files.totalBytes();
        }
        if (works == 0 && videoCount == 0 && fileCount == 0) {
            librarySummary.setText(R.string.library_summary_empty);
        } else {
            librarySummary.setText(getString(R.string.library_summary, works, videoCount,
                    fileCount, LocalFileOps.formatSize(bytes)));
        }
    }

    /** Called by the resource controllers whenever their lists or summaries change. */
    void onResourceDataChanged() {
        if (librarySummary != null && isLibraryTab(currentTab)) {
            updateLibrarySummary();
        }
    }

    private void refreshSpeedStatus() {
        if (speedStatus == null || speedTuner == null) {
            return;
        }
        int trials = speedTuner.totalTrials();
        if (trials == 0) {
            speedStatus.setText(R.string.speed_status_empty);
            return;
        }
        double perImage = speedTuner.preferredPerImageMs();
        String time = perImage >= 1000.0
                ? String.format(Locale.ROOT, "%.1f s", perImage / 1000.0)
                : String.format(Locale.ROOT, "%.0f ms", perImage);
        speedStatus.setText(getString(R.string.speed_status_detail,
                speedTuner.preferredConcurrency(), time, trials));
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /** Slides the shared glass pill to the selected primary tab, stretching slightly in flight. */
    private void updateTabIndicator(boolean animate) {
        if (tabIndicator == null || tabIndicator.getParent() == null) {
            return;
        }
        final View tabBar = findViewById(R.id.tab_bar);
        final View tab = tabForTab(currentTab);
        if (tabBar == null || tab == null) {
            return;
        }
        final int targetTab = currentTab;
        if (tabBar.getWidth() <= 0 || tab.getWidth() <= 0 || bottomDock == null
                || bottomDock.getHeight() <= 0) {
            tabBar.post(() -> {
                if (currentTab == targetTab) {
                    updateTabIndicator(false);
                }
            });
            return;
        }
        int width = Math.max(dp(24), tab.getWidth() - dp(12));
        int height = Math.max(dp(24), bottomDock.getHeight() - dp(16));
        android.view.ViewGroup.LayoutParams raw = tabIndicator.getLayoutParams();
        if (raw instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
            if (lp.width != width || lp.height != height || lp.topMargin != dp(8)) {
                lp.width = width;
                lp.height = height;
                lp.topMargin = dp(8);
                lp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
                tabIndicator.setLayoutParams(lp);
            }
        }
        int targetX = tabBar.getLeft() + tab.getLeft() + dp(6);
        if (tabIndicatorAnimator != null) {
            tabIndicatorAnimator.cancel();
            tabIndicatorAnimator = null;
        }
        if (!animate || Float.isNaN(tabIndicatorTargetX)) {
            tabIndicator.setTranslationX(targetX);
            tabIndicator.setScaleX(1f);
            tabIndicatorTargetX = targetX;
            return;
        }
        final float from = tabIndicator.getTranslationX();
        final float to = targetX;
        tabIndicatorTargetX = to;
        if (Math.abs(from - to) < 1f) {
            tabIndicator.setTranslationX(to);
            tabIndicator.setScaleX(1f);
            return;
        }
        final float travel = Math.min(1f, Math.abs(to - from) / (float) Math.max(1, dp(80)));
        tabIndicatorAnimator = ValueAnimator.ofFloat(0f, 1f);
        tabIndicatorAnimator.setDuration(320L);
        tabIndicatorAnimator.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        tabIndicatorAnimator.addUpdateListener(animation -> {
            float t = (float) animation.getAnimatedValue();
            tabIndicator.setTranslationX(from + (to - from) * t);
            tabIndicator.setScaleX(1f + 0.24f * travel * (float) Math.sin(Math.PI * t));
        });
        tabIndicatorAnimator.start();
    }

    /** Moves the frosted segment pill inside the resource centre. */
    private void updateSegmentIndicator(boolean animate) {
        if (librarySegment == null || librarySegmentIndicator == null
                || librarySegmentItems == null) {
            return;
        }
        final View target = segmentForTab(currentTab);
        if (target == null || !isLibraryTab(currentTab)) {
            return;
        }
        final int targetTab = currentTab;
        if (librarySegment.getWidth() <= 0 || target.getWidth() <= 0
                || librarySegmentItems.getWidth() <= 0) {
            if (!segmentPendingRetry) {
                segmentPendingRetry = true;
                librarySegment.post(() -> {
                    segmentPendingRetry = false;
                    if (isLibraryTab(currentTab)) {
                        updateSegmentIndicator(false);
                    }
                });
            }
            return;
        }
        int width = Math.max(dp(32), target.getWidth() - dp(4));
        int height = Math.max(dp(24), librarySegment.getHeight() - dp(8));
        android.view.ViewGroup.LayoutParams raw = librarySegmentIndicator.getLayoutParams();
        if (raw instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
            if (lp.width != width || lp.height != height) {
                lp.width = width;
                lp.height = height;
                lp.topMargin = dp(4);
                lp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
                librarySegmentIndicator.setLayoutParams(lp);
            }
        }
        float targetX = librarySegmentItems.getLeft() + target.getLeft()
                + (target.getWidth() - width) / 2f;
        if (segmentIndicatorAnimator != null) {
            segmentIndicatorAnimator.cancel();
            segmentIndicatorAnimator = null;
        }
        if (!animate || Float.isNaN(segmentIndicatorTargetX)) {
            librarySegmentIndicator.setTranslationX(targetX);
            librarySegmentIndicator.setScaleX(1f);
            segmentIndicatorTargetX = targetX;
            return;
        }
        final float from = librarySegmentIndicator.getTranslationX();
        final float to = targetX;
        segmentIndicatorTargetX = to;
        if (Math.abs(from - to) < 1f) {
            librarySegmentIndicator.setTranslationX(to);
            librarySegmentIndicator.setScaleX(1f);
            return;
        }
        final float travel = Math.min(1f, Math.abs(to - from) / (float) Math.max(1, target.getWidth()));
        segmentIndicatorAnimator = ValueAnimator.ofFloat(0f, 1f);
        segmentIndicatorAnimator.setDuration(300L);
        segmentIndicatorAnimator.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        segmentIndicatorAnimator.addUpdateListener(animation -> {
            if (currentTab != targetTab) {
                return;
            }
            float t = (float) animation.getAnimatedValue();
            librarySegmentIndicator.setTranslationX(from + (to - from) * t);
            librarySegmentIndicator.setScaleX(1f + 0.18f * travel * (float) Math.sin(Math.PI * t));
        });
        segmentIndicatorAnimator.start();
    }

    private View panelForTab(int index) {
        switch (index) {
            case TAB_GALLERY:
                return panelGallery;
            case TAB_SETTINGS:
                return panelSettings;
            case TAB_FILES:
                return panelFiles;
            case TAB_VIDEOS:
                return panelVideos;
            case TAB_LIBRARY:
                return panelLibrary;
            case TAB_TOOLBOX:
                return panelToolbox;
            default:
                return panelExtract;
        }
    }

    private ImageView iconForTab(int index) {
        switch (index) {
            case TAB_GALLERY:
                return tabGalleryIcon;
            case TAB_SETTINGS:
                return tabSettingsIcon;
            case TAB_FILES:
                return tabFilesIcon;
            case TAB_VIDEOS:
                return tabVideosIcon;
            case TAB_LIBRARY:
                return tabLibraryIcon;
            case TAB_TOOLBOX:
                return tabToolboxIcon;
            default:
                return tabExtractIcon;
        }
    }

    private ImageView bottomIconForTab(int index) {
        switch (mainTabOf(index)) {
            case TAB_LIBRARY:
                return tabLibraryIcon;
            case TAB_SETTINGS:
                return tabSettingsIcon;
            case TAB_TOOLBOX:
                return tabToolboxIcon;
            default:
                return tabExtractIcon;
        }
    }

    /**
     * Smooth tab switch: the incoming panel slides up a little while fading in
     * and its tab icon springs back to full size. Every panel and icon is reset
     * first, so an interrupted animation never leaves a half-faded view behind.
     * Visibility itself is switched synchronously in {@link #showTab(int)}.
     */
    private void animateTabChange(int previous, int index, boolean animate) {
        for (int tab : RESET_TABS) {
            View panel = panelForTab(tab);
            ImageView icon = iconForTab(tab);
            if (panel != null) {
                panel.animate().cancel();
                panel.setAlpha(1f);
                panel.setTranslationY(0f);
                panel.setScaleX(1f);
                panel.setScaleY(1f);
            }
            if (icon != null) {
                icon.animate().cancel();
                icon.setScaleX(1f);
                icon.setScaleY(1f);
            }
        }
        if (!animate) {
            return;
        }
        final float offset = 18f * getResources().getDisplayMetrics().density;
        if (isLibraryTab(index) && !isLibraryTab(previous) && panelLibrary != null) {
            panelLibrary.animate().cancel();
            panelLibrary.setAlpha(0f);
            panelLibrary.setTranslationY(offset * 0.66f);
            panelLibrary.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(300L)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
        }
        View target = panelForTab(index);
        if (target != null) {
            target.animate().cancel();
            target.setAlpha(0f);
            target.setTranslationY(offset);
            target.setScaleX(0.985f);
            target.setScaleY(0.985f);
            target.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(340L)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
        }
        ImageView icon = bottomIconForTab(index);
        animateIconPop(icon);
        if (isLibraryTab(index)) {
            ImageView segmentIcon = iconForTab(index);
            if (segmentIcon != icon) {
                animateIconPop(segmentIcon);
            }
        }
    }

    private void animateIconPop(ImageView icon) {
        if (icon == null) {
            return;
        }
        icon.animate().cancel();
        icon.setScaleX(0.78f);
        icon.setScaleY(0.78f);
        icon.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(420L)
                .setInterpolator(new OvershootInterpolator(1.6f))
                .start();
    }

    private void styleTab(View tab, TextView label, ImageView icon, boolean selected) {
        if (tab != null) {
            tab.setSelected(selected);
        }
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

    FileManagerController files() {
        return files;
    }

    VideoLibraryController videos() {
        return videos;
    }

    CacheController cache() {
        return cache;
    }

    HistoryController history() {
        return history;
    }

    UpdateController update() {
        return update;
    }

    SpeedTuner speedTuner() {
        return speedTuner;
    }

    SpeedStore speedStore() {
        return speedStore;
    }

    ShareSheet shareSheet() {
        if (shareSheet == null) {
            shareSheet = new ShareSheet(this);
        }
        return shareSheet;
    }

    ToolboxController tools() {
        return tools;
    }

    ToolboxController toolbox() {
        return tools;
    }

    ImageSelectionSheet imageSelectionSheet() {
        return imageSelectionSheet;
    }

    /** Runtime permissions needed to list and delete the public album copies. */
    String[] albumPermissions() {
        if (Build.VERSION.SDK_INT >= 33) {
            return new String[]{
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
            };
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
        }
        return new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE};
    }

    boolean hasAlbumPermissions() {
        for (String permission : albumPermissions()) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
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
        // 1.13：文档工具/评论区在同一个 Activity 内，返回时先交给当前内嵌页处理，否则切回提取器。
        if (activeSection == TopSectionBar.SECTION_DOCUMENTS) {
            if (documentsSection != null && documentsSection.handleBack()) return;
            switchTopSection(TopSectionBar.SECTION_EXTRACT, true);
            return;
        }
        if (activeSection == TopSectionBar.SECTION_COMMENTS) {
            switchTopSection(TopSectionBar.SECTION_EXTRACT, true);
            return;
        }
        if (activeSection != TopSectionBar.SECTION_EXTRACT) {
            switchTopSection(TopSectionBar.SECTION_EXTRACT, true);
            return;
        }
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

    /** Called when a row in the 「最近提取」 card is tapped. */
    void fillLinksFromHistory(String link) {
        if (link == null || link.isEmpty() || linksInput == null) {
            return;
        }
        linksInput.setText(link);
        linksInput.setSelection(linksInput.getText().length());
        clipboardHint.setText(R.string.history_filled);
        clipboardHint.setVisibility(View.VISIBLE);
        Toast.makeText(this, R.string.history_filled, Toast.LENGTH_SHORT).show();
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
            Toast.makeText(this, R.string.msg_clipboard_empty, Toast.LENGTH_SHORT).show();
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
        // 1.13：新的分享/启动意图总是回到提取器页。
        switchTopSection(TopSectionBar.SECTION_EXTRACT, false);
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) {
            showTab(TAB_EXTRACT);
        }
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
            Toast.makeText(this, R.string.msg_shared_pasted, Toast.LENGTH_SHORT).show();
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
            Toast.makeText(this, R.string.msg_need_valid_link, Toast.LENGTH_SHORT).show();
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
            Toast.makeText(this, R.string.msg_output_dir_failed, Toast.LENGTH_SHORT).show();
            return;
        }

        publishedUris.clear();
        firstPublishedUri = null;
        firstPublishedIsVideo = false;
        lastSaveDir = null;
        stopRequested = false;
        pauseRequested = false;
        taskQueue.reset();
        List<String> uniqueLinks = new ArrayList<>();
        List<String> duplicates = new ArrayList<>();
        for (String link : links) {
            TaskQueue.Entry entry = taskQueue.addLink(link, PlatformRegistry.detectPlatform(link));
            if (entry == null) {
                duplicates.add(link);
            } else {
                uniqueLinks.add(link);
            }
        }
        setExtractionWorking(true);
        logView.setText("");
        postProgress(0, 100);
        if (uniqueLinks.isEmpty()) {
            setExtractionWorking(false);
            Toast.makeText(this, R.string.msg_all_duplicate_links, Toast.LENGTH_SHORT).show();
            return;
        }
        postLog(getString(R.string.log_task_start, uniqueLinks.size()));
        for (String duplicate : duplicates) {
            postLog(getString(R.string.log_duplicate_link, duplicate));
        }
        postStatus(getString(R.string.status_processing));
        renderQueue();

        String cookie = cookieInput.getText().toString();
        boolean includeVideo = downloadVideo.isChecked();
        boolean selectiveImages = selectiveDownload != null && selectiveDownload.isChecked();
        final Extractor instance;
        try {
            Extractor.Config override = extractorConfigOverride;
            instance = override == null
                    ? new Extractor(cookie, includeVideo)
                    : new Extractor(cookie, includeVideo, override);
        } catch (Throwable t) {
            postLog(getString(R.string.log_init_failed, t.getClass().getSimpleName()
                    + (t.getMessage() == null ? "" : ": " + t.getMessage())));
            finishExtraction(uniqueLinks.size(), false, new ArrayList<>());
            return;
        }
        // Built on the main thread so a stop pressed right after start is seen.
        extractor = instance;
        worker = new Thread(() -> runExtraction(uniqueLinks, root, instance, selectiveImages));
        worker.start();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQUEST_FILES_STORAGE) {
            files.onPermissionResult(granted);
            return;
        }
        if (requestCode != REQUEST_STORAGE || !pendingStart) {
            return;
        }
        pendingStart = false;
        if (!granted) {
            postLog(getString(R.string.log_no_storage_permission));
        }
        startExtraction();
    }

    private void runExtraction(List<String> links, File root, Extractor instance,
                               boolean selectiveImages) {
        int fail = 0;
        boolean cancelled = false;
        List<String> pdfPaths = new ArrayList<>();

        if (isStopRequested(instance)) {
            postLog(getString(R.string.log_task_stopped));
            markRemainingSkipped();
            handler.post(() -> {
                renderQueue();
                finishExtraction(0, true, new ArrayList<>());
            });
            return;
        }

        String cookie = cookieInput == null ? "" : cookieInput.getText().toString();
        BilibiliAdapter.Config biliConfig = bilibiliConfig();
        List<TaskQueue.Entry> initial = taskQueue.snapshot();

        // Phase A：账号主页链接先分页收集、跨页去重，再替换占位条目加入队列。
        for (TaskQueue.Entry entry : initial) {
            if (isStopRequested(instance) || worker == null
                    || Thread.currentThread().isInterrupted()) {
                cancelled = true;
                postLog(getString(R.string.log_task_stopped));
                break;
            }
            if (!entry.account) {
                continue;
            }
            String platform = entry.platform == null || entry.platform.isEmpty()
                    ? PlatformRegistry.DOUYIN : entry.platform;
            taskQueue.update(entry.key, TaskQueue.STATUS_RUNNING, 0.05, "读取账号分页", "");
            postStatus(getString(R.string.status_processing));
            postLog(getString(R.string.log_account_collect, settings.accountMaxPages()));
            renderQueueAsync();
            try {
                final String accountLink = entry.sourceLink;
                AccountBatchCollector.PageLoader loader = cursor ->
                        PlatformRegistry.listAccount(platform, accountLink, cursor, 20,
                                cookie, instance, biliConfig, this::postLog);
                AccountBatchCollector.CollectResult collected = AccountBatchCollector.collect(
                        loader, settings.accountMaxPages(), 2, this::postLog,
                        () -> isStopRequested(instance));
                if (!collected.error.isEmpty()) {
                    postLog(getString(R.string.log_account_failed, collected.error));
                }
                postLog(getString(R.string.log_account_collected,
                        collected.items.size(), collected.pagesLoaded));
                List<TaskQueue.Entry> added = new ArrayList<>();
                if (collected.items.isEmpty()) {
                    fail++;
                    String reason = collected.error.isEmpty()
                            ? "账号下没有可提取的公开作品" : collected.error;
                    taskQueue.update(entry.key, TaskQueue.STATUS_FAILED, 0, "失败", reason);
                    recordHistory(entry.sourceLink, "", "", "", false, reason,
                            SystemClock.elapsedRealtime());
                } else {
                    added = taskQueue.expandAccount(entry.key, collected.items);
                    if (added.isEmpty()) {
                        postLog(getString(R.string.log_duplicate_link, entry.sourceLink));
                    }
                }
                renderQueueAsync();
            } catch (InterruptedException e) {
                cancelled = true;
                postLog(getString(R.string.log_task_stopped));
                break;
            } catch (Exception e) {
                if (isStopRequested(instance)) {
                    cancelled = true;
                    postLog(getString(R.string.log_task_stopped));
                    break;
                }
                String reason = e.getClass().getSimpleName()
                        + (e.getMessage() == null ? "" : ": " + e.getMessage());
                postLog(getString(R.string.log_account_failed, reason));
                recordHistory(entry.sourceLink, entry.id, "", "", false, reason,
                        SystemClock.elapsedRealtime());
                taskQueue.update(entry.key, TaskQueue.STATUS_FAILED, 0, "失败", reason);
                fail++;
                renderQueueAsync();
            }
        }

        List<TaskQueue.Entry> work = new ArrayList<>();
        if (!cancelled) {
            for (TaskQueue.Entry entry : taskQueue.snapshot()) {
                if (!entry.terminal() && !entry.account) {
                    work.add(entry);
                }
            }
        }
        int total = work.size();
        if (total > 0) {
            postLog(getString(R.string.log_work_total, total));
        }

        for (int index = 0; index < total && !cancelled; index++) {
            TaskQueue.Entry entry = work.get(index);
            if (isStopRequested(instance) || worker == null
                    || Thread.currentThread().isInterrupted()) {
                cancelled = true;
                postLog(getString(R.string.log_task_stopped));
                break;
            }
            try {
                while (pauseRequested && !isStopRequested(instance)) {
                    Thread.sleep(50L);
                }
            } catch (InterruptedException e) {
                cancelled = true;
                postLog(getString(R.string.log_task_stopped));
                break;
            }
            if (isStopRequested(instance)) {
                cancelled = true;
                postLog(getString(R.string.log_task_stopped));
                break;
            }
            String line = entry.sourceLink;
            String resolvedId = "";
            long linkStart = SystemClock.elapsedRealtime();
            int current = index + 1;
            postStatus(getString(R.string.status_processing_n, current, total));
            postProgress(index, total);
            postLog("---------- [" + current + "/" + total + "] ----------");
            updateQueueRunning(entry.key, 0.12, "解析内容");
            renderQueueAsync();
            try {
                if (!PlatformRegistry.BILIBILI.equals(entry.platform)
                        && !PlatformRegistry.DOUYIN.equals(entry.platform)) {
                    ContentItem item = PlatformRegistry.extractWebPlatform(
                            entry.platform, line, this::postLog);
                    if (isStopRequested(instance)) {
                        throw new InterruptedException(getString(R.string.log_task_stopped));
                    }
                    resolvedId = item.id;
                    taskQueue.updateMeta(entry.key, item.title, item.author, item.kind);
                    int[] selectedIndices = null;
                    if (selectiveImages && ContentItem.KIND_NOTE.equals(item.kind)
                            && item.imageCandidates != null && item.imageCandidates.size() > 1) {
                        postLog(getString(R.string.log_selective_prompt, item.imageCandidates.size()));
                        postStatus(getString(R.string.status_selecting_images));
                        Extractor.Result selectionResult = new Extractor.Result();
                        selectionResult.imageCandidates = new ArrayList<>(item.imageCandidates);
                        selectedIndices = requestImageSelection(instance, selectionResult);
                        if (selectedIndices == null || selectedIndices.length == 0) {
                            throw new InterruptedException(getString(R.string.log_task_stopped));
                        }
                        postLog(getString(R.string.log_selective_chosen, selectedIndices.length,
                                item.imageCandidates.size()));
                        postStatus(getString(R.string.status_downloading_selected,
                                selectedIndices.length));
                    }
                    updateQueueRunning(entry.key, 0.55, "下载媒体与排版文字");
                    renderQueueAsync();
                    boolean includeVideo = downloadVideo == null || downloadVideo.isChecked();
                    boolean includeAudio = downloadMusic == null || downloadMusic.isChecked();
                    ContentSaver.SaveResult saved = ContentSaver.save(
                            item, root, this::postLog, true, includeVideo, includeAudio,
                            selectedIndices, settings.concurrencyCap(), downloadGate(instance));
                    if (saved.error != null && !saved.error.isEmpty()) {
                        throw new Extractor.ExtractorException(saved.error);
                    }
                    long linkElapsed = SystemClock.elapsedRealtime() - linkStart;
                    if (saved.saveDir != null) {
                        lastSaveDir = saved.saveDir;
                        if (saved.ok > 0) {
                            publishToGallery(saved.saveDir);
                        }
                    }
                    if (saved.textFile != null) {
                        postLog(getString(R.string.log_text_done, saved.textFile.getAbsolutePath()));
                    }
                    recordHistory(line, item.id, item.title, item.author, true, "", linkElapsed);
                    taskQueue.update(entry.key, TaskQueue.STATUS_COMPLETED, 1.0, "完成", "");
                    postProgress(index + 1, total);
                    continue;
                }

                if (PlatformRegistry.BILIBILI.equals(entry.platform)) {
                    ContentItem item = PlatformRegistry.extractBilibili(
                            line, cookie, biliConfig, this::postLog);
                    resolvedId = item.id;
                    taskQueue.updateMeta(entry.key, item.title, item.author, item.kind);
                    updateQueueRunning(entry.key, 0.45, "下载媒体");
                    renderQueueAsync();
                    boolean includeVideo = downloadVideo != null && downloadVideo.isChecked();
                    boolean includeAudio = downloadMusic == null || downloadMusic.isChecked();
                    ContentSaver.SaveResult saved = ContentSaver.save(
                            item, root, this::postLog, true, includeVideo, includeAudio,
                            null, settings.concurrencyCap(), downloadGate(instance));
                    if (saved.error != null && !saved.error.isEmpty()) {
                        throw new Extractor.ExtractorException(saved.error);
                    }
                    long linkElapsed = SystemClock.elapsedRealtime() - linkStart;
                    if (saved.saveDir != null) {
                        lastSaveDir = saved.saveDir;
                        if (saved.ok > 0) {
                            publishToGallery(saved.saveDir);
                        }
                    }
                    recordHistory(line, item.id, item.title, item.author, true, "", linkElapsed);
                    taskQueue.update(entry.key, TaskQueue.STATUS_COMPLETED, 1.0, "完成", "");
                    postProgress(index + 1, total);
                    continue;
                }

                Extractor.Result result;
                String[] resolved = instance.resolvePublic(line, this::postLog);
                String awemeId = resolved[0];
                resolvedId = awemeId;
                String kind = resolved[1];
                if ("note".equals(kind)) {
                    try {
                        result = instance.fetchHttpPublic(line, awemeId, kind, this::postLog);
                        postLog(getString(R.string.log_http_note_data, result.imageUrls.size()));
                    } catch (Exception httpError) {
                        if (isStopRequested(instance)) {
                            throw httpError;
                        }
                        postLog(getString(R.string.log_http_fallback,
                                httpError.getClass().getSimpleName() + ": " + httpError.getMessage()));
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
                                postLog(getString(R.string.log_webview_adopt, abbreviate(imageUrl, 80)));
                            }
                        } else {
                            postLog(wv.error == null || wv.error.isEmpty()
                                    ? getString(R.string.log_webview_no_images)
                                    : getString(R.string.log_webview_prefix, wv.error));
                            throw httpError;
                        }
                    }
                } else {
                    result = instance.fetchHttpPublic(line, awemeId, kind, this::postLog);
                }
                taskQueue.updateMeta(entry.key, result.desc, result.author, result.kind);
                int[] selectedIndices = null;
                if (selectiveImages && "note".equals(result.kind)
                        && result.imageCandidates != null
                        && result.imageCandidates.size() > 1) {
                    postLog(getString(R.string.log_selective_prompt,
                            result.imageCandidates.size()));
                    postStatus(getString(R.string.status_selecting_images));
                    selectedIndices = requestImageSelection(instance, result);
                    if (selectedIndices == null || selectedIndices.length == 0) {
                        throw new InterruptedException(getString(R.string.log_task_stopped));
                    }
                    postLog(getString(R.string.log_selective_chosen,
                            selectedIndices.length, result.imageCandidates.size()));
                    postStatus(getString(R.string.status_downloading_selected,
                            selectedIndices.length));
                }
                int plannedConcurrency = 1;
                int imageCount = selectedIndices != null
                        ? selectedIndices.length
                        : (result.imageCandidates == null ? 0 : result.imageCandidates.size());
                if ("note".equals(result.kind) && imageCount > 0
                        && speedTuner != null) {
                    plannedConcurrency = Math.max(1, Math.min(
                            speedTuner.chooseConcurrency(imageCount),
                            settings.concurrencyCap()));
                    instance.setImageConcurrency(plannedConcurrency);
                    postLog(getString(R.string.log_speed_plan, plannedConcurrency, imageCount));
                }
                updateQueueRunning(entry.key, 0.55, "下载媒体");
                renderQueueAsync();
                long saveStart = SystemClock.elapsedRealtime();
                boolean includeAudio = downloadMusic == null || downloadMusic.isChecked();
                Extractor.SavedResult saved = instance.saveResult(
                        result, root, this::postLog, selectedIndices, includeAudio);
                long saveElapsed = SystemClock.elapsedRealtime() - saveStart;
                if ("note".equals(result.kind) && imageCount > 0 && saved != null && saved.ok > 0
                        && speedTuner != null) {
                    speedTuner.observe(plannedConcurrency, saveElapsed, imageCount, true);
                    if (speedStore != null) {
                        speedStore.save(speedTuner);
                    }
                    handler.post(this::refreshSpeedStatus);
                }
                long linkElapsed = SystemClock.elapsedRealtime() - linkStart;
                lastSaveDir = saved.saveDir;
                updateQueueRunning(entry.key, 0.9, "整理文件");
                publishToGallery(saved.saveDir);
                recordHistory(line, result.awemeId, result.desc, result.author, true, "",
                        linkElapsed);
                File pdfFile = null;
                if ("note".equals(result.kind) && saved.allImagesSaved()
                        && !instance.isStopped()) {
                    pdfFile = buildAutoPdf(result, saved);
                    if (pdfFile != null) {
                        pdfPaths.add(pdfFile.getAbsolutePath());
                    }
                }
                taskQueue.update(entry.key, TaskQueue.STATUS_COMPLETED, 1.0, "完成", "");
                postProgress(index + 1, total);
            } catch (InterruptedException e) {
                cancelled = true;
                postLog(getString(R.string.log_task_stopped));
                taskQueue.update(entry.key, TaskQueue.STATUS_SKIPPED, 0, "已停止", "");
                break;
            } catch (Exception e) {
                if (isStopRequested(instance)) {
                    cancelled = true;
                    postLog(getString(R.string.log_task_stopped));
                    taskQueue.update(entry.key, TaskQueue.STATUS_SKIPPED, 0, "已停止", "");
                    break;
                }
                String reason = e.getClass().getSimpleName()
                        + (e.getMessage() == null ? "" : ": " + e.getMessage());
                postLog(getString(R.string.log_failure, reason));
                recordHistory(line, resolvedId, "", "", false, reason,
                        SystemClock.elapsedRealtime() - linkStart);
                taskQueue.update(entry.key, TaskQueue.STATUS_FAILED, 0, "失败", reason);
                fail++;
            } finally {
                renderQueueAsync();
            }
        }

        if (total == 0 && fail == 0 && !cancelled) {
            // Only possibilities here: all links were account links that resolved to zero
            // items (already counted) or every account placeholder was replaced.
            postLog(getString(R.string.log_task_stopped));
        }
        if (cancelled) {
            markRemainingSkipped();
        }
        postProgress(total, Math.max(1, total));
        final int finalFail = fail;
        final boolean finalCancelled = cancelled;
        final List<String> finalPdfPaths = pdfPaths;
        handler.post(() -> {
            renderQueue();
            finishExtraction(finalFail, finalCancelled, finalPdfPaths);
        });
    }

    private void updateQueueRunning(String key, double progress, String message) {
        if (pauseRequested) {
            taskQueue.update(key, TaskQueue.STATUS_PAUSED, progress, "已暂停", "");
        } else {
            taskQueue.update(key, TaskQueue.STATUS_RUNNING, progress, message, "");
        }
    }

    private void markRemainingSkipped() {
        for (TaskQueue.Entry entry : taskQueue.snapshot()) {
            if (TaskQueue.STATUS_QUEUED.equals(entry.status)
                    || TaskQueue.STATUS_RUNNING.equals(entry.status)
                    || TaskQueue.STATUS_PAUSED.equals(entry.status)) {
                taskQueue.update(entry.key, TaskQueue.STATUS_SKIPPED, 0, "已停止", "");
            }
        }
    }

    private BilibiliAdapter.Config bilibiliConfig() {
        BilibiliAdapter.Config override = bilibiliConfigOverride;
        return override == null ? new BilibiliAdapter.Config() : override;
    }

    private ResumableDownloader.Gate downloadGate(final Extractor instance) {
        return new ResumableDownloader.Gate() {
            @Override
            public boolean isStopped() {
                return stopRequested || instance.isStopped();
            }

            @Override
            public boolean isPaused() {
                return pauseRequested || instance.isPaused();
            }
        };
    }

    private void recordHistory(String link, String awemeId, String title, String author,
                               boolean ok, String message) {
        recordHistory(link, awemeId, title, author, ok, message, 0L);
    }

    private void recordHistory(String link, String awemeId, String title, String author,
                               boolean ok, String message, long durationMs) {
        HistoryController target = history;
        if (target != null) {
            target.record(link, awemeId, title, author, ok, message, durationMs);
        }
    }

    private boolean isStopRequested(Extractor instance) {
        return stopRequested || instance.isStopped();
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
                throw new IOException(getString(R.string.err_pdf_dir_failed, dir.getAbsolutePath()));
            }
            String baseName = "图文_" + Extractor.safeName(result.desc, 40) + "_" + result.awemeId;
            File output = uniquePdfFile(dir, baseName);
            postStatus(getString(R.string.status_pdf_generating, saved.imageFiles.size()));
            PdfExporter.exportFiles(this, saved.imageFiles, output, (current, total) ->
                    postStatus(getString(R.string.status_pdf_progress, current, total)));
            postLog(getString(R.string.log_pdf_done, output.getAbsolutePath()));
            return output;
        } catch (Throwable t) {
            String reason = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            postLog(getString(R.string.log_auto_pdf_failed, reason));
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
            postLog(getString(R.string.log_exported_to_album, GALLERY_ALBUM, published));
        } else {
            postLog(getString(R.string.log_album_failed, dir.getAbsolutePath()));
        }
    }

    private void finishExtraction(int fail, boolean cancelled, List<String> pdfPaths) {
        pauseRequested = false;
        Extractor running = extractor;
        if (running != null) {
            running.setPaused(false);
        }
        renderQueue();
        List<String> paths = pdfPaths == null ? new ArrayList<>() : pdfPaths;
        String pdfPart = paths.isEmpty() ? "" : getString(R.string.status_pdf_suffix, paths.size());
        postProgress(100, 100);
        // Gallery, status and buttons are updated before anything can observe
        // the finished state, so the UI is consistent the moment it is reported.
        refreshGallery();

        if (cancelled) {
            setStatus((fail == 0 ? getString(R.string.status_stopped)
                    : getString(R.string.status_stopped_failed, fail)) + pdfPart);
            setExtractionWorking(false);
            if (!paths.isEmpty()) {
                postLog(getString(R.string.log_generated_pdfs, paths.size()));
                for (String path : paths) {
                    postLog(getString(R.string.log_pdf_path, path));
                }
            }
            return;
        }

        File saved = lastSaveDir;
        String location = saved == null ? "" : getString(R.string.log_save_location, saved.getAbsolutePath());
        if (fail == 0) {
            setStatus(getString(R.string.status_all_success) + pdfPart);
            setExtractionWorking(false);
            AlertDialog.Builder builder = new AlertDialog.Builder(this)
                    .setTitle(R.string.app_name)
                    .setMessage(buildSummaryMessage(0, paths) + location)
                    .setPositiveButton(android.R.string.ok, null);
            if (hasPublishedMedia()) {
                builder.setNeutralButton(R.string.action_view_images, (dialog, which) -> openFirstResult());
            }
            builder.show();
        } else {
            setStatus(getString(R.string.status_finished_failed, fail) + pdfPart);
            setExtractionWorking(false);
            new AlertDialog.Builder(this)
                    .setTitle(R.string.app_name)
                    .setMessage(getString(R.string.msg_task_finished_failed, fail, location))
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }
    }

    private String buildSummaryMessage(int fail, List<String> pdfPaths) {
        StringBuilder sb = new StringBuilder();
        if (fail == 0) {
            sb.append(getString(R.string.summary_all_done));
        } else {
            sb.append(getString(R.string.summary_failed, fail));
        }
        if (pdfPaths.isEmpty()) {
            sb.append(getString(R.string.summary_no_pdf));
        } else {
            sb.append(getString(R.string.summary_pdf_count, pdfPaths.size()));
            int show = Math.min(3, pdfPaths.size());
            for (int i = 0; i < show; i++) {
                sb.append("\n").append(pdfPaths.get(i));
            }
            if (pdfPaths.size() > 3) {
                sb.append(getString(R.string.summary_more_pdfs, pdfPaths.size() - 3));
            }
        }
        return sb.toString();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (activeSection == TopSectionBar.SECTION_COMMENTS && commentsSection != null) {
            commentsSection.onHostResume();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (activeSection == TopSectionBar.SECTION_DOCUMENTS && documentsSection != null) {
            documentsSection.onHostPause();
        } else if (activeSection == TopSectionBar.SECTION_COMMENTS && commentsSection != null) {
            commentsSection.onHostPause();
        }
        if (shareSheet != null) {
            shareSheet.dismiss();
        }
    }

    @Override
    protected void onDestroy() {
        if (documentsSection != null) documentsSection.onHostDestroy();
        if (commentsSection != null) commentsSection.onHostDestroy();
        if (shareSheet != null) {
            shareSheet.dismiss();
            shareSheet = null;
        }
        ImageSelectionSheet sheet = imageSelectionSheet;
        imageSelectionSheet = null;
        if (sheet != null) {
            sheet.dismiss();
        }
        synchronized (selectionLock) {
            if (pendingSelection != null && !pendingSelection.done) {
                pendingSelection.done = true;
                pendingSelection.indices = null;
                selectionLock.notifyAll();
            }
        }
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
            Toast.makeText(this, getString(R.string.msg_cannot_open_image, e.getMessage()), Toast.LENGTH_SHORT).show();
        }
    }

    private void stopExtraction() {
        stopRequested = true;
        pauseRequested = false;
        Extractor running = extractor;
        if (running != null) {
            running.setPaused(false);
            running.stop();
        }
        ImageSelectionSheet sheet = imageSelectionSheet;
        imageSelectionSheet = null;
        if (sheet != null) {
            sheet.dismiss();
        }
        postLog(getString(R.string.log_stop_requested));
        stopButton.setText(R.string.stopping);
        stopButton.setEnabled(false);
        pauseButton.setEnabled(false);
    }

    /** 6.0：暂停 / 继续当前提取任务；下载层保留 .part 断点，继续时使用 Range 续传。 */
    private void togglePause() {
        if (!extractionWorking || stopRequested) {
            return;
        }
        pauseRequested = !pauseRequested;
        Extractor running = extractor;
        if (running != null) {
            running.setPaused(pauseRequested);
        }
        pauseButton.setText(pauseRequested ? R.string.resume : R.string.pause);
        if (pauseRequested) {
            postLog(getString(R.string.log_task_paused));
            postStatus(getString(R.string.status_paused));
            taskQueue.markAllInFlight(TaskQueue.STATUS_RUNNING, TaskQueue.STATUS_PAUSED, "已暂停");
        } else {
            postLog(getString(R.string.log_task_resumed));
            postStatus(getString(R.string.status_processing));
            taskQueue.markAllInFlight(TaskQueue.STATUS_PAUSED, TaskQueue.STATUS_RUNNING, "继续任务");
        }
        renderQueue();
    }

    private void setExtractionWorking(boolean working) {
        extractionWorking = working;
        extractButton.setVisibility(working ? View.GONE : View.VISIBLE);
        extractButton.setEnabled(!working);
        pauseButton.setVisibility(working ? View.VISIBLE : View.GONE);
        pauseButton.setEnabled(working);
        pauseButton.setText(pauseRequested ? R.string.resume : R.string.pause);
        stopButton.setVisibility(working ? View.VISIBLE : View.GONE);
        stopButton.setEnabled(working);
        stopButton.setText(R.string.stop);
        linksInput.setEnabled(!working);
        cookieInput.setEnabled(!working);
        downloadVideo.setEnabled(!working);
        selectiveDownload.setEnabled(!working);
        if (downloadMusic != null) {
            downloadMusic.setEnabled(!working);
        }
        pasteButton.setEnabled(!working);
        clearInputButton.setEnabled(!working);
        renderQueue();
    }

    // ------------------------------------------------------------------
    // 6.0 Task queue card
    // ------------------------------------------------------------------
    private void renderQueueAsync() {
        handler.post(this::renderQueue);
    }

    private void clearFinishedQueue() {
        if (extractionWorking) {
            return;
        }
        int removed = taskQueue.clearTerminal();
        renderQueue();
        if (removed > 0) {
            Toast.makeText(this, getString(R.string.queue_cleared, removed),
                    Toast.LENGTH_SHORT).show();
        }
    }

    void renderQueue() {
        if (queueList == null || queueSummary == null || queueEmpty == null) {
            return;
        }
        List<TaskQueue.Entry> entries = taskQueue.snapshot();
        StringBuilder signature = new StringBuilder();
        signature.append(extractionWorking ? 'w' : 'i');
        for (TaskQueue.Entry item : entries) {
            signature.append('|').append(item.key).append(':').append(item.status)
                    .append(':').append(Math.round(item.progress * 100))
                    .append(':').append(item.title == null ? "" : item.title)
                    .append(':').append(item.error == null ? "" : item.error);
        }
        if (signature.toString().equals(lastQueueSignature)) {
            return;
        }
        lastQueueSignature = signature.toString();
        boolean wasEmpty = lastQueueCount == 0;
        lastQueueCount = entries.size();
        int completed = 0;
        int failed = 0;
        int active = 0;
        int terminal = 0;
        for (TaskQueue.Entry entry : entries) {
            if (TaskQueue.STATUS_COMPLETED.equals(entry.status)) {
                completed++;
            } else if (TaskQueue.STATUS_FAILED.equals(entry.status)) {
                failed++;
            } else if (TaskQueue.STATUS_QUEUED.equals(entry.status)
                    || TaskQueue.STATUS_RUNNING.equals(entry.status)
                    || TaskQueue.STATUS_PAUSED.equals(entry.status)) {
                active++;
            }
            if (entry.terminal()) {
                terminal++;
            }
        }
        if (entries.isEmpty()) {
            queueSummary.setText(R.string.queue_summary_empty);
            queueEmpty.setVisibility(View.VISIBLE);
            queueList.setVisibility(View.GONE);
        } else {
            queueSummary.setText(getString(R.string.queue_summary,
                    entries.size(), completed, failed, active));
            queueEmpty.setVisibility(View.GONE);
            queueList.setVisibility(View.VISIBLE);
        }
        if (queueClearButton != null) {
            queueClearButton.setVisibility(terminal > 0 && !extractionWorking
                    ? View.VISIBLE : View.GONE);
            queueClearButton.setEnabled(!extractionWorking);
        }
        queueList.removeAllViews();
        int show = Math.min(entries.size(), 6);
        for (int i = 0; i < show; i++) {
            queueList.addView(buildQueueRow(entries.get(i)));
        }
        if (entries.size() > show) {
            TextView more = new TextView(this);
            more.setText(getString(R.string.queue_more, entries.size() - show));
            more.setTextSize(11f);
            more.setTextColor(getColor(R.color.muted));
            more.setPadding(0, dp(4), 0, dp(2));
            queueList.addView(more);
        }
        if (wasEmpty && !entries.isEmpty() && queueCard != null) {
            // 克制的进入动画：仅在新任务队列首次出现时淡入，不参与每次进度刷新，
            // 避免逐帧重建视图与过度重绘。
            queueCard.setAlpha(0.82f);
            queueCard.animate().alpha(1f).setDuration(180L)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    private View buildQueueRow(TaskQueue.Entry entry) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(7), 0, dp(5));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBaselineAligned(false);

        TextView badge = new TextView(this);
        String platform = entry.platform == null || entry.platform.isEmpty()
                ? PlatformRegistry.DOUYIN : entry.platform;
        badge.setText(PlatformRegistry.displayName(platform));
        badge.setTextSize(10f);
        badge.setTextColor(getColor(R.color.accent));
        badge.setBackgroundResource(R.drawable.status_pill_bg);
        badge.setPadding(dp(8), dp(2), dp(8), dp(2));
        top.addView(badge);

        TextView title = new TextView(this);
        String label = entry.title == null ? "" : entry.title.replace('\n', ' ').trim();
        if (label.isEmpty()) {
            label = entry.sourceLink == null ? "" : entry.sourceLink;
        }
        title.setText(label);
        title.setTextSize(13f);
        title.setTextColor(getColor(R.color.ink));
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.setMarginStart(dp(8));
        top.addView(title, titleLp);

        TextView status = new TextView(this);
        status.setText(queueStatusText(entry));
        status.setTextSize(11f);
        status.setSingleLine(true);
        status.setTextColor(queueStatusColor(entry.status));
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.setMarginStart(dp(8));
        top.addView(status, statusLp);
        row.addView(top);

        if (TaskQueue.STATUS_RUNNING.equals(entry.status)
                || TaskQueue.STATUS_PAUSED.equals(entry.status)) {
            ProgressBar bar = new ProgressBar(this, null,
                    android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);
            bar.setProgress((int) Math.round(entry.progress * 100));
            bar.setProgressDrawable(getDrawable(R.drawable.progress_track));
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(4));
            barLp.topMargin = dp(5);
            row.addView(bar, barLp);
        }
        if (TaskQueue.STATUS_FAILED.equals(entry.status)
                && entry.error != null && !entry.error.isEmpty()) {
            TextView error = new TextView(this);
            error.setText(entry.error);
            error.setTextSize(11f);
            error.setTextColor(getColor(R.color.danger));
            error.setMaxLines(2);
            error.setEllipsize(TextUtils.TruncateAt.END);
            error.setPadding(0, dp(3), 0, 0);
            row.addView(error);
        }
        return row;
    }

    private String queueStatusText(TaskQueue.Entry entry) {
        String status = entry.status == null ? "" : entry.status;
        switch (status) {
            case TaskQueue.STATUS_QUEUED:
                return getString(R.string.queue_status_queued);
            case TaskQueue.STATUS_RUNNING:
                return getString(R.string.queue_progress_text,
                        getString(R.string.queue_status_running),
                        (int) Math.round(entry.progress * 100));
            case TaskQueue.STATUS_PAUSED:
                return getString(R.string.queue_progress_text,
                        getString(R.string.queue_status_paused),
                        (int) Math.round(entry.progress * 100));
            case TaskQueue.STATUS_COMPLETED:
                return getString(R.string.queue_status_completed);
            case TaskQueue.STATUS_FAILED:
                return getString(R.string.queue_status_failed);
            case TaskQueue.STATUS_CANCELLED:
                return getString(R.string.queue_status_cancelled);
            case TaskQueue.STATUS_SKIPPED:
                return getString(R.string.queue_status_skipped);
            default:
                return status;
        }
    }

    private int queueStatusColor(String status) {
        if (TaskQueue.STATUS_COMPLETED.equals(status)) {
            return getColor(R.color.accent);
        }
        if (TaskQueue.STATUS_FAILED.equals(status)) {
            return getColor(R.color.danger);
        }
        if (TaskQueue.STATUS_RUNNING.equals(status)
                || TaskQueue.STATUS_PAUSED.equals(status)) {
            return getColor(R.color.ink);
        }
        return getColor(R.color.muted);
    }

    TaskQueue taskQueue() {
        return taskQueue;
    }

    boolean isPauseRequested() {
        return pauseRequested;
    }

    void openImagePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        pendingImages = new ArrayList<>();
        try {
            startActivityForResult(intent, REQUEST_PDF_IMAGES);
        } catch (Exception e) {
            Toast.makeText(this, getString(R.string.msg_cannot_open_picker, e.getMessage()), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (documentsSection != null && documentsSection.onActivityResult(requestCode, resultCode, data)) {
            return;
        }
        if (requestCode == REQUEST_DELETE_MEDIA) {
            files.onMediaDeleteRequestResult(resultCode == RESULT_OK);
            return;
        }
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
            Toast.makeText(this, R.string.msg_no_images_picked, Toast.LENGTH_SHORT).show();
            return;
        }
        exportSelectedImages(uris);
    }

    private void exportSelectedImages(List<Uri> uris) {
        File dir = pdfDirectory();
        if (!dir.exists() && !dir.mkdirs()) {
            Toast.makeText(this, R.string.msg_output_dir_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
                .format(new Date());
        File output = new File(dir, "图片合集_" + stamp + ".pdf");

        postProgress(0, 100);
        Thread pdfWorker = new Thread(() -> {
            try {
                postStatus(getString(R.string.status_converting_images, uris.size()));
                postLog(getString(R.string.log_start_image_pdf, uris.size()));
                PdfExporter.export(this, uris, output, (current, total) ->
                        postProgress(current, total));
                postLog(getString(R.string.log_pdf_done, output.getAbsolutePath()));
                handler.post(() -> {
                    postProgress(100, 100);
                    postStatus(getString(R.string.status_pdf_done));
                    new AlertDialog.Builder(this)
                            .setTitle(R.string.app_name)
                            .setMessage(getString(R.string.msg_pdf_saved, output.getAbsolutePath()))
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                });
            } catch (Exception e) {
                postLog(getString(R.string.log_image_pdf_failed, e.getMessage()));
                handler.post(() -> {
                    postStatus(getString(R.string.status_pdf_failed));
                    new AlertDialog.Builder(this)
                            .setTitle(R.string.app_name)
                            .setMessage(getString(R.string.msg_pdf_failed_detail, e.getMessage()))
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                });
            }
        });
        pdfWorker.start();
    }

    // ------------------------------------------------------------------
    // Selective image download
    // ------------------------------------------------------------------

    private static final class SelectionResponse {
        boolean done;
        int[] indices;
    }

    /**
     * Called on the extraction worker thread after a note's image list is
     * fetched. Shows the selection sheet and blocks until the user confirms,
     * stops the task, or the activity goes away. Returns null when the task
     * should be treated as stopped.
     */
    private int[] requestImageSelection(final Extractor instance,
                                        final Extractor.Result result)
            throws InterruptedException {
        if (isStopRequested(instance)) {
            return null;
        }
        final SelectionResponse response = new SelectionResponse();
        synchronized (selectionLock) {
            pendingSelection = response;
        }
        handler.post(() -> {
            synchronized (selectionLock) {
                if (pendingSelection != response || response.done) {
                    return;
                }
            }
            if (isFinishing() || isDestroyed() || isStopRequested(instance)) {
                completeSelection(response, null);
                return;
            }
            final ImageSelectionSheet sheet = new ImageSelectionSheet(this);
            imageSelectionSheet = sheet;
            sheet.show(instance, result, new ImageSelectionSheet.Callback() {
                @Override
                public void onConfirm(int[] selectedIndices) {
                    if (imageSelectionSheet == sheet) {
                        imageSelectionSheet = null;
                    }
                    completeSelection(response, selectedIndices);
                }

                @Override
                public void onStop() {
                    if (imageSelectionSheet == sheet) {
                        imageSelectionSheet = null;
                    }
                    stopRequested = true;
                    instance.stop();
                    completeSelection(response, null);
                }
            });
        });
        synchronized (selectionLock) {
            while (!response.done) {
                if (stopRequested || instance.isStopped()
                        || Thread.currentThread().isInterrupted()) {
                    response.done = true;
                    response.indices = null;
                    dismissImageSelection();
                    break;
                }
                try {
                    selectionLock.wait(100L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    response.done = true;
                    response.indices = null;
                    dismissImageSelection();
                    return null;
                }
            }
            if (pendingSelection == response) {
                pendingSelection = null;
            }
            return response.indices;
        }
    }

    private void completeSelection(SelectionResponse response, int[] indices) {
        synchronized (selectionLock) {
            if (response.done) {
                return;
            }
            response.indices = indices;
            response.done = true;
            selectionLock.notifyAll();
        }
    }

    private void dismissImageSelection() {
        handler.post(() -> {
            ImageSelectionSheet sheet = imageSelectionSheet;
            imageSelectionSheet = null;
            if (sheet != null) {
                sheet.dismiss();
            }
        });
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
