package com.douyin.extractor;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 1.063 评论区抓取与分析页面（属于提取工具，与文档工具中心分开）。
 *
 * 本版重点：
 * - 所有输入框与报告区显式设置深色文字/提示颜色，避免输入链接后文字不可见；
 * - 抓取失败时把原因与排查建议直接写进大报告区，不再只显示在一行小字里；
 * - 报告包含完整评论摘录（按热度），并将「导出 AI 数据」输出为下个版本独立文字分析大模型预留的 JSON；
 * - 支持 B 站公开评论（含 b23.tv 短链）、Reddit 公开评论 JSON、静态公开网页评论区；
 *   抖音/X 等需要签名或登录的评论接口不绕过。
 */
public class CommentAnalysisActivity extends Activity {
    private static final int COLOR_BG = 0xFFF4F6FB;
    private static final int COLOR_INK = 0xFF0F172A;
    private static final int COLOR_MUTED = 0xFF475569;
    private static final int COLOR_PRIMARY = 0xFF1D4ED8;
    private static final int COLOR_DANGER = 0xFFB91C1C;
    private static final int COLOR_CARD = 0xFFFFFFFF;
    private static final int COLOR_HINT = 0xFF94A3B8;

    private EditText linkInput;
    private EditText cookieInput;
    private TextView status;
    private TextView reportLabel;
    private TextView engineInfo;
    private TextView modelStatus;
    private Button modelButton;
    private EditText reportView;
    private Button fetchButton;
    private Button saveButton;
    private Button copyButton;
    private Button exportButton;
    private Button pasteButton;
    private ScrollView scrollView;
    private Typeface font;
    private View rootView;
    private String lastReport = "";
    private String lastRequestJson = "";
    private String lastSource = "";
    private boolean working;
    private boolean hasReport;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        font = Typeface.DEFAULT;
        LocalTextAnalysisBackend.install(getApplicationContext());
        buildUi();
        loadFontAsync();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshEngineInfo();
    }

    /** 8MB 中文字体异步加载，避免首屏主线程阻塞。 */
    private void loadFontAsync() {
        final android.content.res.AssetManager assets = getAssets();
        new Thread(() -> {
            Typeface loaded = null;
            try {
                loaded = Typeface.createFromAsset(assets, "fonts/NotoSansSC-Regular.otf");
            } catch (Throwable ignored) {
                // Fall back to system font.
            }
            final Typeface result = loaded;
            if (result == null) return;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                font = result;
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

    private Button button(String label, boolean primary, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(13f);
        button.setTextColor(primary ? 0xFFFFFFFF : COLOR_INK);
        button.setBackground(rounded(primary ? COLOR_PRIMARY : COLOR_CARD, 14f));
        button.setOnClickListener(listener);
        return button;
    }

    private Button compactButton(String label, View.OnClickListener listener) {
        Button b = button(label, false, listener);
        b.setTextSize(12f);
        b.setPadding(dp(4), 0, dp(4), 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setSingleLine(true);
        b.setIncludeFontPadding(false);
        return b;
    }

    /** 顶栏返回按钮：固定足够宽高与内边距，避免默认 Button 内边距 + 76dp×40dp 固定尺寸裁切文字或缩小点击区。 */
    private Button backButton() {
        Button back = button("← 返回", false, v -> finish());
        back.setPadding(dp(10), 0, dp(10), 0);
        back.setMinWidth(0);
        back.setMinimumWidth(0);
        back.setMinHeight(dp(44));
        back.setMinimumHeight(dp(44));
        back.setGravity(Gravity.CENTER);
        back.setSingleLine(true);
        back.setIncludeFontPadding(false);
        back.setContentDescription("返回上一页");
        return back;
    }

    private EditText inputField(String hint, float textSize, int inputType) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setTextSize(textSize);
        input.setTypeface(font);
        // 显式深色文字与提示色：防止部分 ROM/深色模式下白底白字导致“输入链接但看不到文字”。
        input.setTextColor(COLOR_INK);
        input.setHintTextColor(COLOR_HINT);
        input.setInputType(inputType);
        input.setBackground(rounded(COLOR_CARD, 14f));
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        return input;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COLOR_BG);
        root.setFitsSystemWindows(true);

        // 1.11 统一顶部三段切换栏，大模型评论区页高亮右侧项；点击可横切提取器/文档工具。
        TopSectionBar topBar = new TopSectionBar(this);
        TopSectionNav.attach(this, topBar, TopSectionBar.SECTION_COMMENTS);
        root.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(TopSectionBar.BAR_HEIGHT_DP)));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(14), dp(12), dp(14), dp(10));
        header.setBackgroundColor(COLOR_INK);
        Button back = backButton();
        header.addView(back, new LinearLayout.LayoutParams(dp(88), dp(44)));
        TextView title = new TextView(this);
        title.setText("评论区抓取分析");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(18f);
        title.setTypeface(font, Typeface.BOLD);
        title.setPadding(dp(12), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        scrollView = scroll;
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14), dp(12), dp(14), dp(24));
        scroll.addView(body);

        TextView intro = new TextView(this);
        intro.setText("公开评论区抓取与分析：支持 B 站视频公开评论（含 b23.tv 短链，可填 Cookie 提高额度）、Reddit 公开帖子评论及静态公开网页评论区。输出概览、讨论主题、高频关键词、高频提问、情感倾向与完整评论摘录；报告区可编辑/复制；在「本地模型管理」下载 Qwen3 GGUF 后可启用独立文字分析大模型离线分析，也可导出 AI 数据。抖音与 X 的评论接口需要签名/登录，本工具不绕过访问控制。");
        intro.setTextSize(12.5f);
        intro.setTextColor(COLOR_MUTED);
        intro.setTypeface(font);
        intro.setLineSpacing(dp(2), 1f);
        body.addView(intro);

        LinearLayout linkRow = new LinearLayout(this);
        linkRow.setOrientation(LinearLayout.HORIZONTAL);
        linkRow.setGravity(Gravity.CENTER_VERTICAL);
        linkInput = inputField("粘贴视频/帖子/文章链接（支持 b23.tv 短链）", 14f,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        linkInput.setSingleLine(true);
        linkRow.addView(linkInput, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pasteButton = compactButton("粘贴", v -> pasteFromClipboard());
        LinearLayout.LayoutParams pasteLp = new LinearLayout.LayoutParams(dp(64), dp(44));
        pasteLp.setMargins(dp(8), 0, 0, 0);
        linkRow.addView(pasteButton, pasteLp);
        LinearLayout.LayoutParams linkLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        linkLp.topMargin = dp(10);
        body.addView(linkRow, linkLp);

        cookieInput = inputField("Cookie（可选，仅用于 B 站公开评论请求）", 12.5f,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        cookieInput.setSingleLine(true);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = dp(8);
        body.addView(cookieInput, lp2);

        engineInfo = new TextView(this);
        engineInfo.setTextColor(COLOR_MUTED);
        engineInfo.setTextSize(11.5f);
        engineInfo.setTypeface(font);
        engineInfo.setPadding(0, dp(8), 0, 0);
        body.addView(engineInfo);

        LinearLayout modelRow = new LinearLayout(this);
        modelRow.setOrientation(LinearLayout.HORIZONTAL);
        modelRow.setGravity(Gravity.CENTER_VERTICAL);
        modelRow.setPadding(0, dp(4), 0, 0);
        modelStatus = new TextView(this);
        modelStatus.setTextColor(COLOR_MUTED);
        modelStatus.setTextSize(11.5f);
        modelStatus.setTypeface(font);
        modelRow.addView(modelStatus, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        modelButton = compactButton("本地模型管理", v ->
                startActivity(new android.content.Intent(this, LocalModelActivity.class)));
        modelRow.addView(modelButton, new LinearLayout.LayoutParams(dp(112), dp(44)));
        body.addView(modelRow);
        refreshEngineInfo();

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(10), 0, 0);
        fetchButton = button("抓取并分析", true, v -> startFetch());
        fetchButton.setMinHeight(dp(48));
        actions.addView(fetchButton, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(actions);

        LinearLayout secondary = new LinearLayout(this);
        secondary.setOrientation(LinearLayout.HORIZONTAL);
        secondary.setPadding(0, dp(8), 0, 0);
        saveButton = compactButton("保存 TXT", v -> saveReport());
        copyButton = compactButton("复制报告", v -> copyReport());
        exportButton = compactButton("导出 AI 数据", v -> exportAiData());
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, dp(44), 1f);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, dp(44), 1f);
        b2.setMargins(dp(6), 0, 0, 0);
        LinearLayout.LayoutParams b3 = new LinearLayout.LayoutParams(0, dp(44), 1f);
        b3.setMargins(dp(6), 0, 0, 0);
        secondary.addView(saveButton, b1);
        secondary.addView(copyButton, b2);
        secondary.addView(exportButton, b3);
        body.addView(secondary);
        setActionButtonsEnabled(false);

        status = new TextView(this);
        status.setText("等待输入链接");
        status.setTextSize(13f);
        status.setTextColor(COLOR_PRIMARY);
        status.setTypeface(font);
        status.setPadding(0, dp(10), 0, dp(6));
        body.addView(status);

        reportLabel = new TextView(this);
        reportLabel.setText("分析结果（可编辑 / 可复制）");
        reportLabel.setTextSize(14f);
        reportLabel.setTextColor(COLOR_INK);
        reportLabel.setTypeface(font, Typeface.BOLD);
        reportLabel.setPadding(0, dp(4), 0, dp(6));
        body.addView(reportLabel);

        reportView = new EditText(this);
        reportView.setHint("分析报告会显示在这里，可继续编辑后保存或复制");
        reportView.setTextSize(14f);
        reportView.setTypeface(font);
        // 关键修复：显式设置深色正文与灰色提示，避免白底上看不到输入/报告文字。
        reportView.setTextColor(COLOR_INK);
        reportView.setHintTextColor(COLOR_HINT);
        reportView.setGravity(Gravity.TOP | Gravity.START);
        reportView.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        reportView.setBackground(rounded(COLOR_CARD, 16f));
        reportView.setPadding(dp(14), dp(14), dp(14), dp(14));
        reportView.setMinHeight(dp(380));
        reportView.setLineSpacing(dp(2), 1f);
        reportView.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateActionButtons();
            }
        });
        body.addView(reportView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        rootView = root;
        setContentView(root);
    }

    @Override
    public void onBackPressed() {
        // 1.11：评论区分析返回统一回到顶部「提取器」主页面。
        TopSectionNav.open(this, TopSectionBar.SECTION_EXTRACT);
    }

    private void refreshEngineInfo() {
        if (engineInfo != null) engineInfo.setText(TextAnalysisEngine.engineDescription());
        if (modelStatus != null) {
            modelStatus.setText(LocalModelManager.get(getApplicationContext()).statusLine());
        }
    }

    private void pasteFromClipboard() {
        if (working) return;
        ClipboardManager manager = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (manager == null || !manager.hasPrimaryClip()) {
            toast("剪贴板为空");
            return;
        }
        ClipData clip = manager.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            toast("剪贴板为空");
            return;
        }
        CharSequence seq = clip.getItemAt(0).coerceToText(this);
        String text = seq == null ? "" : seq.toString().trim();
        if (text.isEmpty()) {
            toast("剪贴板没有文字");
            return;
        }
        String url = CommentFetcher.extractFirstUrl(text);
        linkInput.setText(url.isEmpty() ? text : url);
        linkInput.setSelection(linkInput.getText().length());
        toast(url.isEmpty() ? "已粘贴内容" : "已粘贴链接");
    }

    private void startFetch() {
        if (working) return;
        final String link = linkInput.getText().toString().trim();
        if (link.isEmpty()) {
            toast("请先粘贴链接");
            status.setTextColor(COLOR_DANGER);
            status.setText("请先粘贴链接");
            return;
        }
        final String cookie = cookieInput.getText().toString().trim();
        working = true;
        hasReport = false;
        lastReport = "";
        lastRequestJson = "";
        setBusyUi(true);
        hideKeyboard();
        status.setTextColor(COLOR_PRIMARY);
        status.setText("正在抓取公开评论并分析…");
        reportView.setText("正在抓取并分析，请稍候…\n\n提示：B 站 b23.tv 短链会自动解析；普通网页只读取直接写在 HTML 里的静态评论文字。");
        scrollToReport();
        new Thread(() -> {
            final long now = System.currentTimeMillis();
            try {
                CommentFetcher.Result result = CommentFetcher.fetch(link, cookie, 5,
                        message -> postUi(() -> {
                            if (working && status != null) status.setText(message);
                        }));
                if (TextAnalysisEngine.isModelAvailable()) {
                    postUi(() -> {
                        if (working && status != null) {
                            status.setText("评论已抓取，正在调用本地文字分析大模型（约需 20–60 秒）…");
                        }
                    });
                }
                CommentAnalyzer.Analysis analysis = CommentAnalyzer.analyze(result, now);
                TextAnalysisEngine.Output output = TextAnalysisEngine.run(result, analysis, now);
                final String report = output.report;
                final String title = result.sourceTitle == null ? "" : result.sourceTitle;
                final int fetchedCount = result.comments.size();
                final int reportedCount = result.totalReported;
                final int positive = analysis.positive;
                final int neutral = analysis.neutral;
                final int negative = analysis.negative;
                postUi(() -> {
                    working = false;
                    setBusyUi(false);
                    hasReport = !report.trim().isEmpty();
                    lastReport = report;
                    lastRequestJson = output.requestJson;
                    lastSource = link;
                    reportView.setText(report);
                    reportView.clearFocus();
                    reportView.scrollTo(0, 0);
                    updateActionButtons();
                    status.setTextColor(COLOR_PRIMARY);
                    String prefix = title.isEmpty() ? "" : title + " · ";
                    String more = reportedCount > fetchedCount
                            ? "（页面显示共 " + reportedCount + " 条）" : "";
                    String model = output.usedModel ? " · 模型：" + output.modelName : "";
                    status.setText("抓取完成：" + prefix + fetchedCount + " 条公开评论" + more
                            + " · 正面 " + positive + " / 中性 " + neutral + " / 负面 " + negative + model);
                    scrollToReport();
                });
            } catch (final Exception e) {
                final String message = e.getMessage() == null || e.getMessage().isEmpty()
                        ? e.getClass().getSimpleName() : e.getMessage();
                postUi(() -> {
                    working = false;
                    setBusyUi(false);
                    hasReport = false;
                    lastReport = "";
                    lastRequestJson = "";
                    status.setTextColor(COLOR_DANGER);
                    status.setText("抓取失败：" + message);
                    reportView.setText(buildFailureGuide(message));
                    reportView.clearFocus();
                    reportView.scrollTo(0, 0);
                    updateActionButtons();
                    scrollToReport();
                    toast("抓取失败，请查看报告区的排查建议");
                });
            }
        }, "comment-fetch").start();
    }

    private String buildFailureGuide(String message) {
        return "未能获取评论文字\n\n"
                + "原因：" + message + "\n\n"
                + "排查建议：\n"
                + "1. 确认链接可公开访问：B 站视频支持 BV 号、av 号与 b23.tv / bili2233.cn 短链；Reddit 支持 /comments/<id> 帖子链接。\n"
                + "2. 普通网页只能读取直接写在 HTML 里的静态评论；由脚本动态加载、需要登录或验证码的评论区不会绕过访问控制。\n"
                + "3. 抖音评论区需要平台签名/登录态，X / Twitter 公开接口不提供评论列表，本工具不绕过访问限制。\n"
                + "4. B 站可填写 Cookie 提高评论额度；遇到风控/限流请稍后再试。\n"
                + "5. 若链接来自分享口令，请重新复制完整链接，或直接点击上方「粘贴」按钮。";
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null && linkInput != null) {
                imm.hideSoftInputFromWindow(linkInput.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
            // 个别 ROM 没有输入法服务，不影响抓取。
        }
    }

    private void scrollToReport() {
        if (scrollView == null || reportLabel == null) return;
        scrollView.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            scrollView.smoothScrollTo(0, Math.max(0, reportLabel.getTop()));
        });
    }

    private void postUi(Runnable action) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            action.run();
        });
    }

    private void setBusyUi(boolean value) {
        if (fetchButton != null) {
            fetchButton.setEnabled(!value);
            fetchButton.setAlpha(value ? 0.45f : 1f);
            fetchButton.setText(value ? "抓取中…" : "抓取并分析");
        }
        if (linkInput != null) linkInput.setEnabled(!value);
        if (cookieInput != null) cookieInput.setEnabled(!value);
        if (pasteButton != null) {
            pasteButton.setEnabled(!value);
            pasteButton.setAlpha(value ? 0.45f : 1f);
        }
        updateActionButtons();
    }

    private void setActionButtonsEnabled(boolean enabled) {
        Button[] buttons = {saveButton, copyButton, exportButton};
        for (Button button : buttons) {
            if (button == null) continue;
            button.setEnabled(enabled);
            button.setAlpha(enabled ? 1f : 0.45f);
        }
    }

    private void updateActionButtons() {
        boolean can = !working && hasReport && reportView != null
                && !reportView.getText().toString().trim().isEmpty();
        setActionButtonsEnabled(can);
    }

    private void copyReport() {
        if (working) return;
        String report = reportView.getText().toString().trim();
        if (report.isEmpty()) {
            toast("报告为空，请先抓取分析");
            return;
        }
        ClipboardManager manager = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (manager != null) {
            manager.setPrimaryClip(ClipData.newPlainText("comment_report", report));
            toast("已复制报告");
        }
    }

    private File reportDir() throws java.io.IOException {
        File base = getExternalFilesDir(android.os.Environment.DIRECTORY_DOCUMENTS);
        File dir = new File(base == null ? getFilesDir() : base, "comment_reports");
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new java.io.IOException("无法创建报告目录");
        }
        return dir;
    }

    private void saveReport() {
        if (working) return;
        final String report = reportView.getText().toString().trim();
        if (report.isEmpty()) {
            toast("报告为空，请先抓取分析");
            return;
        }
        try {
            File dir = reportDir();
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(new Date());
            File out = new File(dir, "comments_" + stamp + ".txt");
            OfficeDocumentToolkit.writeText(out, report);
            status.setTextColor(COLOR_PRIMARY);
            status.setText("报告已保存：" + out.getAbsolutePath());
            toast("已保存报告");
        } catch (Exception e) {
            toast("保存失败：" + e.getMessage());
        }
    }

    private void exportAiData() {
        if (working) return;
        if (lastRequestJson == null || lastRequestJson.trim().isEmpty() || "{}".equals(lastRequestJson.trim())) {
            toast("请先完成一次分析再导出 AI 数据");
            return;
        }
        try {
            File dir = reportDir();
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(new Date());
            File out = new File(dir, "comments_" + stamp + "_ai.json");
            OfficeDocumentToolkit.writeText(out, lastRequestJson);
            status.setTextColor(COLOR_PRIMARY);
            status.setText("AI 数据已保存：" + out.getAbsolutePath()
                    + "（" + TextAnalysisContract.SCHEMA_VERSION + " / " + TextAnalysisContract.PROMPT_VERSION + "）");
            toast("已导出 AI 分析数据");
        } catch (Exception e) {
            toast("导出失败：" + e.getMessage());
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
