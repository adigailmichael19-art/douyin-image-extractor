package com.douyin.extractor;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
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
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 1.02 评论区抓取与分析页面（属于提取工具，与文档工具中心分开）。
 * 支持 B 站公开评论与静态公开网页评论区；抖音/X 等需签名或登录的评论接口不绕过。
 */
public class CommentAnalysisActivity extends Activity {
    private EditText linkInput;
    private EditText cookieInput;
    private TextView status;
    private EditText reportView;
    private Button fetchButton;
    private Button saveButton;
    private Typeface font;
    private View rootView;
    private String lastReport = "";
    private String lastSource = "";
    private boolean working;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        font = Typeface.DEFAULT;
        buildUi();
        loadFontAsync();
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
        button.setTextColor(primary ? 0xFFFFFFFF : 0xFF0F172A);
        button.setBackground(rounded(primary ? 0xFF1D4ED8 : 0xFFFFFFFF, 14f));
        button.setOnClickListener(listener);
        return button;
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
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14), dp(12), dp(14), dp(24));
        scroll.addView(body);

        TextView intro = new TextView(this);
        intro.setText("公开评论区抓取与分析：支持 B 站公开评论（可填 Cookie 提高额度）及静态公开网页评论区；输出概览、热评、高频关键词与轻量情感倾向。抖音与 X 的评论接口需要签名/登录，本工具不绕过访问控制。");
        intro.setTextSize(12.5f);
        intro.setTextColor(0xFF475569);
        intro.setTypeface(font);
        intro.setLineSpacing(dp(2), 1f);
        body.addView(intro);

        linkInput = new EditText(this);
        linkInput.setHint("粘贴视频/帖子/文章链接");
        linkInput.setTextSize(14f);
        linkInput.setTypeface(font);
        linkInput.setBackground(rounded(0xFFFFFFFF, 14f));
        linkInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        body.addView(linkInput, lp);

        cookieInput = new EditText(this);
        cookieInput.setHint("Cookie（可选，仅用于 B 站公开评论请求）");
        cookieInput.setTextSize(12.5f);
        cookieInput.setTypeface(font);
        cookieInput.setBackground(rounded(0xFFFFFFFF, 14f));
        cookieInput.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = dp(8);
        body.addView(cookieInput, lp2);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(10), 0, 0);
        fetchButton = button("抓取并分析", true, v -> startFetch());
        actions.addView(fetchButton, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        saveButton = button("保存报告 TXT", false, v -> saveReport());
        saveButton.setEnabled(false);
        saveButton.setAlpha(0.45f);
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        saveLp.setMargins(dp(8), 0, 0, 0);
        actions.addView(saveButton, saveLp);
        body.addView(actions);

        status = new TextView(this);
        status.setText("等待输入链接");
        status.setTextSize(13f);
        status.setTextColor(0xFF1D4ED8);
        status.setTypeface(font);
        status.setPadding(0, dp(10), 0, dp(6));
        body.addView(status);

        reportView = new EditText(this);
        reportView.setHint("分析报告会显示在这里，可继续编辑后保存");
        reportView.setTextSize(13.5f);
        reportView.setTypeface(font);
        reportView.setGravity(Gravity.TOP | Gravity.START);
        reportView.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        reportView.setBackground(rounded(0xFFFFFFFF, 16f));
        reportView.setPadding(dp(14), dp(14), dp(14), dp(14));
        reportView.setMinHeight(dp(360));
        reportView.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                if (saveButton != null) updateSaveEnabled();
            }
        });
        body.addView(reportView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        rootView = root;
        setContentView(root);
    }

    private void startFetch() {
        if (working) return;
        final String link = linkInput.getText().toString().trim();
        if (link.isEmpty()) {
            toast("请先粘贴链接");
            return;
        }
        final String cookie = cookieInput.getText().toString().trim();
        working = true;
        setBusyUi(true);
        status.setText("正在抓取公开评论并分析…");
        new Thread(() -> {
            try {
                CommentFetcher.Result result = CommentFetcher.fetch(link, cookie, 3,
                        message -> { /* 日志在结果摘要中体现 */ });
                CommentAnalyzer.Analysis analysis = CommentAnalyzer.analyze(
                        result.comments, result.sourceTitle.isEmpty()
                                ? result.sourceUrl : result.sourceTitle + " · " + result.sourceUrl);
                final String report = analysis.report;
                postUi(() -> {
                    working = false;
                    setBusyUi(false);
                    lastReport = report;
                    lastSource = link;
                    reportView.setText(report);
                    saveButton.setEnabled(!report.trim().isEmpty());
                    saveButton.setAlpha(1f);
                    String title = result.sourceTitle.isEmpty() ? "" : result.sourceTitle + " · ";
                    status.setText("抓取完成：" + title + result.comments.size() + " 条公开评论"
                            + (result.totalReported > result.comments.size()
                            ? "（页面显示共 " + result.totalReported + " 条）" : "")
                            + " · 正面 " + analysis.positive + " / 负面 " + analysis.negative);
                });
            } catch (final Exception e) {
                postUi(() -> {
                    working = false;
                    setBusyUi(false);
                    status.setText("抓取失败：" + e.getMessage());
                    toast("抓取失败：" + e.getMessage());
                    updateSaveEnabled();
                });
            }
        }, "comment-fetch").start();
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
        if (saveButton != null) {
            saveButton.setEnabled(!value && !reportView.getText().toString().trim().isEmpty());
            saveButton.setAlpha(saveButton.isEnabled() ? 1f : 0.45f);
        }
        if (linkInput != null) linkInput.setEnabled(!value);
        if (cookieInput != null) cookieInput.setEnabled(!value);
    }

    private void updateSaveEnabled() {
        boolean hasText = !reportView.getText().toString().trim().isEmpty();
        saveButton.setEnabled(!working && hasText);
        saveButton.setAlpha(saveButton.isEnabled() ? 1f : 0.45f);
    }

    private void saveReport() {
        if (working) return;
        final String report = reportView.getText().toString().trim();
        if (report.isEmpty()) {
            toast("报告为空，请先抓取分析");
            return;
        }
        try {
            File base = getExternalFilesDir(android.os.Environment.DIRECTORY_DOCUMENTS);
            File dir = new File(base == null ? getFilesDir() : base, "comment_reports");
            if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory()) {
                throw new java.io.IOException("无法创建报告目录");
            }
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(new Date());
            File out = new File(dir, "comments_" + stamp + ".txt");
            OfficeDocumentToolkit.writeText(out, report);
            status.setText("报告已保存：" + out.getAbsolutePath());
            toast("已保存报告");
        } catch (Exception e) {
            toast("保存失败：" + e.getMessage());
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
