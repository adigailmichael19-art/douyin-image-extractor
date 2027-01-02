package com.douyin.extractor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 1.10：本地文字分析大模型管理页。
 * 展示推荐/极速模型目录，支持断点下载（ModelScope → hf-mirror → HuggingFace 自动回退、SHA-256 校验）、
 * 取消、删除、设为当前模型，以及从系统文件选择器导入本地 GGUF。
 */
public class LocalModelActivity extends Activity implements LocalModelManager.Listener {
    private static final int REQUEST_IMPORT = 1101;
    private static final int COLOR_BG = 0xFFF4F6FB;
    private static final int COLOR_INK = 0xFF0F172A;
    private static final int COLOR_MUTED = 0xFF475569;
    private static final int COLOR_PRIMARY = 0xFF1D4ED8;
    private static final int COLOR_DANGER = 0xFFB91C1C;
    private static final int COLOR_CARD = 0xFFFFFFFF;
    private static final int COLOR_LINE = 0xFFE2E8F0;

    private LocalModelManager manager;
    private LinearLayout cardsContainer;
    private TextView activeText;
    private TextView runtimeText;
    private ProgressBar topProgress;
    private TextView topProgressText;
    private View rootView;
    private Typeface font = Typeface.DEFAULT;
    private final Map<String, ProgressBar> cardProgress = new HashMap<>();
    private final Map<String, TextView> cardProgressText = new HashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        manager = LocalModelManager.get(getApplicationContext());
        buildUi();
        loadFontAsync();
    }

    @Override
    protected void onStart() {
        super.onStart();
        manager.addListener(this);
        renderAll();
    }

    @Override
    protected void onStop() {
        super.onStop();
        manager.removeListener(this);
    }

    @Override
    public void onModelsChanged() {
        if (isFinishing() || isDestroyed()) return;
        renderAll();
    }

    @Override
    public void onDownloadProgress() {
        if (isFinishing() || isDestroyed()) return;
        updateProgressViews();
    }

    private void loadFontAsync() {
        final android.content.res.AssetManager assets = getAssets();
        new Thread(() -> {
            Typeface loaded = null;
            try {
                loaded = Typeface.createFromAsset(assets, "fonts/NotoSansSC-Regular.otf");
            } catch (Throwable ignored) {
                // 使用系统字体。
            }
            final Typeface result = loaded;
            if (result == null) return;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                font = result;
                applyTypeface(rootView, result);
            });
        }, "model-font-loader").start();
    }

    private void applyTypeface(View view, Typeface typeface) {
        if (view == null || typeface == null) return;
        if (view instanceof TextView) {
            TextView tv = (TextView) view;
            tv.setTypeface(typeface, tv.getTypeface() == null ? Typeface.NORMAL : tv.getTypeface().getStyle());
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) applyTypeface(group.getChildAt(i), typeface);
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

    private GradientDrawable cardBackground() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_CARD);
        bg.setCornerRadius(dp(16f));
        bg.setStroke(dp(1), COLOR_LINE);
        return bg;
    }

    private Button button(String label, boolean primary, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(13f);
        b.setTextColor(primary ? 0xFFFFFFFF : COLOR_INK);
        b.setBackground(rounded(primary ? COLOR_PRIMARY : COLOR_CARD, 12f));
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setSingleLine(true);
        b.setIncludeFontPadding(false);
        b.setOnClickListener(listener);
        return b;
    }

    private Button backButton() {
        Button back = button("← 返回", false, v -> finish());
        back.setPadding(dp(10), 0, dp(10), 0);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("返回上一页");
        return back;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(value);
        tv.setTextSize(size);
        tv.setTextColor(color);
        tv.setTypeface(font, bold ? Typeface.BOLD : Typeface.NORMAL);
        tv.setLineSpacing(dp(2), 1f);
        return tv;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COLOR_BG);
        root.setFitsSystemWindows(true);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(14), dp(12), dp(14), dp(10));
        header.setBackgroundColor(COLOR_INK);
        Button back = backButton();
        header.addView(back, new LinearLayout.LayoutParams(dp(88), dp(44)));
        TextView title = text("本地文字大模型", 18f, 0xFFFFFFFF, true);
        title.setPadding(dp(12), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14), dp(12), dp(14), dp(28));
        scroll.addView(body);

        TextView intro = text("独立文字分析大模型完全在手机本地运行（llama.cpp + GGUF），下载完成后分析评论区不需要联网、不上传评论。APK 不内置模型文件，保持安装包精简；当前提供 " + LocalModelCatalog.all().size() + " 个可下载模型（Qwen3 / Qwen2.5、Gemma 3、Llama 3.2、SmolLM2、Phi-3.5、Mistral，约 378 MB–4.07 GB，非千问模型会按各自对话模板构造提示词）。推荐 Qwen3 1.7B Q3_K_M（约 896 MB）；低内存机型可选 Qwen3 0.6B Q4_K_M（约 378 MB），高配机型可尝试 4B / 8B 或 Gemma 3 4B / Phi-3.5 / Mistral 7B，下载前请预留比模型大 1GB 以上的可用空间。下载源按 ModelScope → hf-mirror → HuggingFace 自动回退，支持断点续传与 SHA-256 校验。", 12.5f, COLOR_MUTED, false);
        body.addView(intro);

        LinearLayout statusCard = new LinearLayout(this);
        statusCard.setOrientation(LinearLayout.VERTICAL);
        statusCard.setBackground(cardBackground());
        statusCard.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = dp(12);
        body.addView(statusCard, statusLp);

        TextView statusTitle = text("当前分析引擎", 14f, COLOR_INK, true);
        statusCard.addView(statusTitle);
        activeText = text("", 13f, COLOR_PRIMARY, true);
        activeText.setPadding(0, dp(6), 0, 0);
        statusCard.addView(activeText);
        runtimeText = text("", 12f, COLOR_MUTED, false);
        runtimeText.setPadding(0, dp(4), 0, 0);
        statusCard.addView(runtimeText);
        topProgressText = text("", 12f, COLOR_MUTED, false);
        topProgressText.setPadding(0, dp(8), 0, 0);
        topProgressText.setVisibility(View.GONE);
        statusCard.addView(topProgressText);
        topProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        topProgress.setMax(1000);
        topProgress.setVisibility(View.GONE);
        LinearLayout.LayoutParams tpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        tpLp.topMargin = dp(6);
        statusCard.addView(topProgress, tpLp);

        TextView catalogTitle = text("可选模型", 14f, COLOR_INK, true);
        catalogTitle.setPadding(0, dp(16), 0, dp(8));
        body.addView(catalogTitle);

        cardsContainer = new LinearLayout(this);
        cardsContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(cardsContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        rootView = root;
        setContentView(root);
    }

    private void renderAll() {
        if (cardsContainer == null) return;
        cardProgress.clear();
        cardProgressText.clear();
        cardsContainer.removeAllViews();
        boolean supported = NativeLlamaRuntime.INSTANCE.isSupported();
        activeText.setText("当前模型：" + (manager.activeFile() != null
                ? manager.activeTitle() : "未就绪（" + manager.activeTitle() + "）"));
        runtimeText.setText(supported
                ? "设备支持 arm64-v8a 本地推理；未下载模型时评论区分析自动使用离线规则。"
                : "当前设备 ABI 不支持本地推理（需要 arm64-v8a），评论区分析使用离线规则。");
        List<LocalModelCatalog.ModelSpec> specs = LocalModelCatalog.all();
        for (LocalModelCatalog.ModelSpec spec : specs) {
            View card = buildModelCard(spec);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(10);
            cardsContainer.addView(card, lp);
        }
        View importedCard = buildImportedCard();
        LinearLayout.LayoutParams lpIm = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpIm.bottomMargin = dp(10);
        cardsContainer.addView(importedCard, lpIm);
        updateProgressViews();
    }

    private View buildModelCard(final LocalModelCatalog.ModelSpec spec) {
        final boolean ready = manager.isReady(spec);
        final boolean active = ready && spec.id.equals(manager.activeId());
        final LocalModelManager.DownloadState st = manager.progress();
        final boolean busy = st != null && st.isActive();
        final boolean thisBusy = busy && spec.id.equals(st.specId);
        final File part = LocalModelStore.partFile(manager.root(), spec);
        final long partBytes = part.isFile() ? part.length() : 0;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBackground());
        card.setPadding(dp(14), dp(14), dp(14), dp(14));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = text(spec.displayName, 14f, COLOR_INK, true);
        titleRow.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView badge = text(spec.sizeLabel(), 12f, COLOR_PRIMARY, true);
        badge.setBackground(rounded(0xFFEFF6FF, 8f));
        badge.setPadding(dp(8), dp(3), dp(8), dp(3));
        titleRow.addView(badge);
        card.addView(titleRow);

        TextView meta = text("量化 " + spec.quantization + " · " + spec.sizeWithBytes()
                + " · SHA-256 已固定", 11.5f, COLOR_MUTED, false);
        meta.setPadding(0, dp(4), 0, 0);
        card.addView(meta);
        TextView desc = text(spec.description, 12.5f, COLOR_MUTED, false);
        desc.setPadding(0, dp(6), 0, 0);
        card.addView(desc);

        String status;
        if (thisBusy) status = "任务进行中：" + LocalModelManager.progressLabel(st);
        else if (ready) status = active ? "状态：使用中" : "状态：已下载，可设为当前模型";
        else if (st != null && "error".equals(st.phase) && spec.id.equals(st.specId)) status = "下载失败：" + st.error + "（可重试，已下载分片会续传）";
        else if (partBytes > 0) status = "状态：已下载 " + LocalModelStore.humanSize(partBytes) + "，可继续下载";
        else status = "状态：未下载";
        TextView stateView = text(status, 12.5f, (st != null && "error".equals(st.phase) && spec.id.equals(st.specId)) ? COLOR_DANGER : COLOR_MUTED, false);
        stateView.setPadding(0, dp(8), 0, 0);
        card.addView(stateView);

        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        barLp.topMargin = dp(6);
        card.addView(bar, barLp);
        TextView progressText = text("", 12f, COLOR_PRIMARY, false);
        progressText.setVisibility(View.GONE);
        progressText.setPadding(0, dp(4), 0, 0);
        card.addView(progressText);
        cardProgress.put(spec.id, bar);
        cardProgressText.put(spec.id, progressText);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(10), 0, 0);
        if (thisBusy) {
            if ("import".equals(st.phase)) {
                row.addView(button("导入中…", false, null), actionLp(0, true));
            } else {
                row.addView(button("取消下载", false, v -> {
                    manager.cancelActiveTask();
                    toast("正在取消，已下载分片会保留以便续传");
                }), actionLp(0, true));
            }
        } else if (busy) {
            row.addView(button("其他任务进行中", false, null), actionLp(0, true));
        } else if (ready) {
            if (!active) {
                row.addView(button("设为当前模型", true, v -> {
                    manager.setActiveId(spec.id);
                    toast("已切换到 " + spec.shortName);
                }), actionLp(0, true));
                row.addView(button("删除", false, v -> confirmDelete(spec, false)), actionLp(8, false));
            } else {
                row.addView(button("使用中", false, null), actionLp(0, true));
                row.addView(button("删除", false, v -> confirmDelete(spec, false)), actionLp(8, false));
            }
        } else {
            row.addView(button(partBytes > 0 ? "继续下载" : "下载模型", true, v -> startDownload(spec)),
                    actionLp(0, true));
            if (partBytes > 0) {
                row.addView(button("清除分片", false, v -> {
                    LocalModelStore.deleteRecursively(LocalModelStore.modelDir(manager.root(), spec));
                    renderAll();
                }), actionLp(8, false));
            }
        }
        card.addView(row);
        return card;
    }

    private View buildImportedCard() {
        final boolean hasImported = manager.hasImported();
        final boolean active = hasImported && LocalModelCatalog.IMPORTED_ID.equals(manager.activeId());
        final LocalModelManager.DownloadState st = manager.progress();
        final boolean busy = st != null && st.isActive();
        final boolean thisBusy = busy && LocalModelCatalog.IMPORTED_ID.equals(st.specId);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBackground());
        card.setPadding(dp(14), dp(14), dp(14), dp(14));

        TextView name = text("导入本地 GGUF 模型", 14f, COLOR_INK, true);
        card.addView(name);
        String detail;
        if (hasImported) {
            File f = LocalModelStore.importedFile(manager.root());
            detail = "已导入：" + LocalModelStore.humanSize(f.length()) + " · " + f.getName()
                    + "\n支持 Qwen / Gemma / Llama 3 / Phi-3.5 / Mistral 等按文件名自动匹配对话模板；Qwen3 文件名含 qwen3 时自动启用非思考模式。";
        } else {
            detail = "从手机文件选择器导入已有的 .gguf 模型（需自备文件，应用会复制到私有目录并校验 GGUF 文件头）。建议使用 Qwen3 / Qwen2.5 / Gemma 3 / Llama 3.2 / Phi-3.5 / Mistral 等 GGUF（按文件名自动匹配对话模板，Qwen3 自动启用非思考模式）。";
        }
        TextView desc = text(detail, 12.5f, COLOR_MUTED, false);
        desc.setPadding(0, dp(6), 0, 0);
        card.addView(desc);

        String status;
        if (thisBusy) status = "正在导入：" + LocalModelManager.progressLabel(st);
        else if (hasImported) status = active ? "状态：使用中" : "状态：已导入，可设为当前模型";
        else if (st != null && "error".equals(st.phase) && LocalModelCatalog.IMPORTED_ID.equals(st.specId))
            status = "导入失败：" + st.error;
        else status = "状态：未导入";
        TextView stateView = text(status, 12.5f, COLOR_MUTED, false);
        stateView.setPadding(0, dp(8), 0, 0);
        card.addView(stateView);

        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        barLp.topMargin = dp(6);
        card.addView(bar, barLp);
        TextView progressText = text("", 12f, COLOR_PRIMARY, false);
        progressText.setVisibility(View.GONE);
        progressText.setPadding(0, dp(4), 0, 0);
        card.addView(progressText);
        cardProgress.put(LocalModelCatalog.IMPORTED_ID, bar);
        cardProgressText.put(LocalModelCatalog.IMPORTED_ID, progressText);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(10), 0, 0);
        if (thisBusy) {
            row.addView(button("导入中…", false, null), actionLp(0, true));
        } else if (busy) {
            row.addView(button("其他任务进行中", false, null), actionLp(0, true));
        } else if (hasImported) {
            if (!active) {
                row.addView(button("设为当前模型", true, v -> {
                    manager.setActiveId(LocalModelCatalog.IMPORTED_ID);
                    toast("已切换到导入的本地模型");
                }), actionLp(0, true));
                row.addView(button("重新导入", false, v -> pickImportFile()), actionLp(8, false));
                row.addView(button("删除", false, v -> confirmDelete(null, true)), actionLp(8, false));
            } else {
                row.addView(button("使用中", false, null), actionLp(0, true));
                row.addView(button("重新导入", false, v -> pickImportFile()), actionLp(8, false));
                row.addView(button("删除", false, v -> confirmDelete(null, true)), actionLp(8, false));
            }
        } else {
            row.addView(button("导入 GGUF 文件", true, v -> pickImportFile()), actionLp(0, true));
        }
        card.addView(row);
        return card;
    }

    private LinearLayout.LayoutParams actionLp(int leftMarginDp, boolean weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, weight ? 1f : 0f);
        lp.leftMargin = dp(leftMarginDp);
        if (!weight) {
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        }
        return lp;
    }

    private void updateProgressViews() {
        LocalModelManager.DownloadState st = manager.progress();
        boolean active = st != null && st.isActive();
        if (topProgress != null && topProgressText != null) {
            if (active) {
                topProgressText.setVisibility(View.VISIBLE);
                topProgressText.setText(("import".equals(st.phase) ? "正在导入本地模型：" : "正在下载/校验本地模型：")
                        + LocalModelManager.progressLabel(st));
                topProgress.setVisibility(View.VISIBLE);
                int value = st.total > 0 ? (int) Math.max(0, Math.min(1000, st.downloaded * 1000L / st.total)) : 0;
                topProgress.setProgress(value);
                if ("verify".equals(st.phase) || "prepare".equals(st.phase)) topProgress.setIndeterminate(true);
                else topProgress.setIndeterminate(false);
            } else if (st != null && "error".equals(st.phase)) {
                topProgressText.setVisibility(View.VISIBLE);
                topProgressText.setText("下载/导入失败：" + st.error);
                topProgress.setVisibility(View.GONE);
            } else {
                topProgressText.setVisibility(View.GONE);
                topProgress.setVisibility(View.GONE);
            }
        }
        for (Map.Entry<String, ProgressBar> e : cardProgress.entrySet()) {
            ProgressBar bar = e.getValue();
            TextView tv = cardProgressText.get(e.getKey());
            boolean show = st != null && e.getKey().equals(st.specId) && st.isActive();
            if (bar != null) bar.setVisibility(show ? View.VISIBLE : View.GONE);
            if (tv != null) {
                tv.setVisibility(show ? View.VISIBLE : View.GONE);
                if (show) {
                    tv.setText(LocalModelManager.progressLabel(st));
                    if ("download".equals(st.phase) || "downloading".equals(st.phase) || "import".equals(st.phase)) {
                        int value = st.total > 0 ? (int) Math.max(0, Math.min(1000, st.downloaded * 1000L / st.total)) : 0;
                        bar.setIndeterminate(false);
                        bar.setProgress(value);
                    } else if ("verify".equals(st.phase) || "prepare".equals(st.phase)) {
                        bar.setIndeterminate(true);
                    }
                }
            }
        }
    }

    private void startDownload(LocalModelCatalog.ModelSpec spec) {
        manager.clearError();
        boolean started = manager.startDownload(spec);
        if (!started) toast("已有下载/导入任务在进行");
        else renderAll();
    }

    private void confirmDelete(final LocalModelCatalog.ModelSpec spec, final boolean imported) {
        String name = imported ? "已导入的本地模型" : spec.shortName;
        String size = imported ? LocalModelStore.humanSize(LocalModelStore.importedFile(manager.root()).length())
                : spec.sizeLabel();
        new AlertDialog.Builder(this)
                .setTitle("删除模型")
                .setMessage("确定删除「" + name + "」吗？将释放约 " + size + " 空间，下次使用需要重新下载或导入。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) -> {
                    boolean ok = imported ? manager.deleteImported() : manager.deleteModel(spec);
                    if (!ok) toast("任务进行中，暂时不能删除");
                    else {
                        toast("已删除");
                        renderAll();
                    }
                })
                .show();
    }

    private void pickImportFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, REQUEST_IMPORT);
        } catch (Exception e) {
            toast("无法打开文件选择器：" + e.getMessage());
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_IMPORT || resultCode != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null) return;
        manager.clearError();
        if (!manager.startImport(uri)) {
            toast("已有下载/导入任务在进行");
            return;
        }
        toast("开始导入 GGUF，请保持应用在前台");
        renderAll();
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
